# А4 Sequence - путь транзакции

**Чего не хватало:** [architecture.md](../../../docs/architecture.md) показывал happy path, но не полный отказ и компенсацию
**Что сделано:** добавлены три сценария и разделены возврат из публикации, broker confirm и фактическая запись consumer. На sequence `->>` - sync HTTP/JDBC либо внутренний Java-вызов, `-->>` - ответ, `-)` - async AMQP; протокол подписан у внешних вызовов

## 1 Happy path

```mermaid
sequenceDiagram
    actor T as Терминал / мерчант
    participant G as Gateway
    participant S as Switch
    participant A as Authorization
    participant C as Card Management
    participant B as BIN Lookup
    participant P as PostgreSQL
    participant M as Merchant Acquirer
    participant Q as RabbitMQ
    participant L as Logger
    T->>G: sync HTTP POST /api/transactions, mti 0100
    G->>G: validate
    G->>S: sync HTTP route
    S->>S: BIN table → issuerId
    S->>A: sync HTTP POST /api/internal/authorize
    A->>C: sync HTTP GET /api/cards/{pan}
    C-->>A: Card
    A->>B: sync HTTP GET /api/bin/{bin}
    B-->>A: Optional issuer (enrichment only)
    A->>A: status → expiry → balance
    A->>P: sync JDBC upsertLimitUsage, fetch RRN block при необходимости
    P-->>A: лимиты обновлены
    A->>C: sync HTTP POST /api/cards/{pan}/reserve
    C->>P: sync JDBC lock card, save reservation, balance -= amount, outbox PENDING
    P-->>C: commit
    C-->>A: резерв создан
    A-->>S: APPROVED, 00, rrn, authCode
    S->>M: sync HTTP POST /api/simulator/merchant/fee
    M-->>S: fee либо null при ошибке
    S-)Q: async AMQP smp.transactions / transaction.log
    Note over S,Q: LoggerClient возвращает true после convertAndSend, ACK не ожидает
    par Ответ инициатору
        S-->>G: APPROVED, 00
        G-->>T: sync HTTP ответ
    and Асинхронное логирование
        Q-)L: transaction-log
        L->>P: sync JDBC store transaction
        Note over L,P: Порядок commit относительно ответа клиенту не фиксирован
    end
```

Сохранение в Logger может произойти как раньше, так и позже ответа клиенту. Outbox карты обрабатывается независимо после commit резервирования; его путь показан в [А3](03-component.md) и [А5](05-rabbitmq.md). ACK брокера, даже если его дождаться, не равен commit в БД consumer. В E2E нужно дождаться появления записи в пределах заданного времени

## 2 Declined - BLOCKED

```mermaid
sequenceDiagram
    actor T as Инициатор
    participant G as Gateway
    participant S as Switch
    participant A as Authorization
    participant C as Card Management
    participant B as BIN Lookup
    participant M as Merchant Acquirer
    participant Q as RabbitMQ
    participant L as Logger
    T->>G: sync HTTP POST /api/transactions
    G->>S: sync HTTP route
    S->>A: sync HTTP authorize
    A->>C: sync HTTP GET card
    C-->>A: status BLOCKED
    A->>B: sync HTTP BIN enrichment
    B-->>A: issuer или empty
    A-->>S: DECLINED, 05, CARD_BLOCKED
    Note over A,C: Нет reserve и изменения limit_usage в этой ветке
    S->>M: sync HTTP fee (также после отказа Authorization)
    M-->>S: fee / null
    S-)Q: async AMQP: declined transaction
    par Ответ инициатору
        S-->>G: DECLINED, 05, CARD_BLOCKED
        G-->>T: Ответ
    and Асинхронный журнал
        Q-)L: async AMQP: transaction-log → store
    end
```

Останавливается резервирование, но не вся обработка: Switch всё равно запрашивает комиссию и пытается опубликовать отказ. Ошибка публикации DECLINED не вызывает rollback

## 3 Reversal (mti 0400) - реализация и требование

```mermaid
sequenceDiagram
    actor T as Инициатор
    participant G as Gateway
    participant S as Switch
    participant A as Authorization
    participant C as Card Management
    participant Q as RabbitMQ
    T->>G: sync HTTP transaction mti 0100
    G->>S: sync HTTP route
    S->>A: sync HTTP POST /api/internal/authorize
    A->>C: sync HTTP POST /api/cards/{pan}/reserve (amount, rrn)
    C-->>A: balance уменьшен, reservation RESERVED
    A-->>S: APPROVED, 00
    Note over S: Далее fee-вызов как в happy path
    S-)Q: async AMQP: convertAndSend
    Note over S,A: Reversal - mti 0400 по заданию, реализованный транспорт HTTP rollback
    alt Синхронное AmqpException - реализовано
        Note over S,Q: LoggerClient возвращает false
        S->>A: sync HTTP POST /api/internal/rollback (rrn, pan, amount)
        A->>C: sync HTTP POST /api/cards/{pan}/rollback
        C->>C: При успехе: вернуть баланс, reservation ROLLED_BACK
        C-->>A: rollback result
        A-->>S: rollback response / ошибка
        Note over A,C: limit_usage в Authorization не уменьшается
        S-->>G: DECLINED, responseCode 96
        G-->>T: System error
    else Нет confirm за 2 s - требуемый сценарий, не реализован
        S->>S: По заданию: ожидать publisher confirm не более 2 s
        S->>A: По заданию: sync HTTP rollback (rrn, pan, amount)
        A->>C: sync HTTP POST /api/cards/{pan}/rollback
        C->>C: Возврат баланса и reservation ROLLED_BACK при успехе
        C-->>A: rollback result
        A-->>S: rollback result
        S-->>G: По заданию: DECLINED, 96
        G-->>T: По заданию: System error
        Note over S,Q: Фактически LoggerClient не ждёт confirm, без исключения send вернётся APPROVED
    end
```

`mti 0400` - обозначение reversal в условии, но фактический внутренний `RollbackRequest` содержит только rrn/pan/amount. Gateway валидирует входящий MTI строго как `0100`. На схеме reversal показан через HTTP rollback, с отдельной веткой для требования об ожидании confirm. Switch возвращает `96` даже при неуспешном rollback, поэтому возврат денег проверяется отдельно

## Источники

Порядок вызовов и публикация отказов: [RouteService.java](../../../services/switch/src/main/java/com/processing/service/RouteService.java), [AuthServiceImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java), [MerchantAcquirerClient.java](../../../services/switch/src/main/java/com/processing/service/MerchantAcquirerClient.java). Публикация без ожидания ACK: [LoggerClient.java](../../../services/switch/src/main/java/com/processing/service/LoggerClient.java), настройка confirm - [application.yml](../../../services/switch/src/main/resources/application.yml). Компенсация: [AuthorizationClient.java](../../../services/switch/src/main/java/com/processing/service/AuthorizationClient.java), [CardManagementClientImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/client/CardManagementClientImpl.java), [CardServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/CardServiceImpl.java), [Reservation.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/Reservation.java). MTI и ответы: [RollbackRequest.java](../../../services/common/src/main/java/com/processing/common/dto/authorization/RollbackRequest.java), [TransactionRequestValidator.java](../../../services/gateway/src/main/java/com/processing/gateway/validation/TransactionRequestValidator.java), [AuthorizationResponse.java](../../../services/common/src/main/java/com/processing/common/dto/authorization/AuthorizationResponse.java). Consumer и outbox: [TransactionLogListener.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/listener/TransactionLogListener.java), [TransactionService.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/service/TransactionService.java), [OutboxProcessor.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxProcessor.java), [OutboxEventProcessorImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxEventProcessorImpl.java), [CardEventListener.java](../../../services/notification-service/src/main/java/com/processing/notification/listener/CardEventListener.java)
