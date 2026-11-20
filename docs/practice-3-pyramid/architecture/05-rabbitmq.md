# А5 RabbitMQ-топология

**Чего не хватало:** текстовая таблица в [architecture.md](../../../docs/architecture.md) не показывала полный маршрут сообщения и DLQ
**Что сделано:** два тракта exchange → queue → consumer, dead-letter bindings и область действия TTL. На этой диаграмме все стрелки с сообщениями - async AMQP; SQL явно выделен

```mermaid
flowchart TB
    S["Switch / LoggerClient"] -.->|"publish: transaction.log"| TX["smp.transactions<br/>topic, durable"]
    TX -.->|"binding: transaction.log"| TQ["transaction-log<br/>durable; x-max-delivery=3"]
    TQ -.->|"consume"| L["TransactionLogListener → TransactionService"]
    L -->|"sync JDBC"| P[("PostgreSQL: transactions")]
    TQ -.->|"dead-letter при reject/nack без requeue"| TD["smp.transactions.dlx<br/>direct, durable"]
    TD -.->|"binding: transaction-log"| TL["transaction-log-dlq<br/>x-message-ttl=60000 ms"]
    C["CMS OutboxEventProcessorImpl"] -.->|"publish: card.EventClass"| CX["smp.card-events<br/>topic, durable"]
    CX -.->|"binding: card.*"| CQ["card-notifications<br/>durable; x-max-delivery=3"]
    CQ -.->|"consume"| N["CardEventListener"]
    N -->|"sync JDBC"| NP[("PostgreSQL: notifications")]
    CQ -.->|"dead-letter при reject/nack без requeue"| CD["smp.card-events.dlx<br/>direct, durable"]
    CD -.->|"binding: card-notifications"| CL["card-notifications-dlq<br/>x-message-ttl=60000 ms"]
```

| Механизм | Факт реализации | Что проверять |
|---|---|---|
| Publisher confirms | CORRELATED настроен у Switch и CMS; оба отправителя не ожидают результат | Отдельно inject NACK / отсутствие ACK; требование 2 s пока не обеспечено |
| Switch publish fail | `LoggerClient.log` ловит AmqpException; APPROVED → HTTP rollback → клиенту 96 | Исключение send, возврат баланса, статус резерва, отдельная проверка limit_usage |
| Consumer retry | В queue arguments есть `x-max-delivery=3`; явной конфигурации listener retry на 3 попытки нет | Сообщение с ошибкой: посчитать доставки, проверить DLQ; проверить фактическое число попыток |
| Outbox retry | По умолчанию interval=1000 ms, maxRetryCount=3; исключение → retryCount++; на пороге FAILED | Три вызова с ошибкой; FAILED не выбирается как PENDING; это отдельный механизм от consumer retry |
| DLQ TTL | 60000 ms у обеих DLQ | Попавшее в DLQ сообщение истекает; это не задержка повторной доставки |
| Eventual consistency | Logger и Notification сохраняют данные в отдельных consumer | Polling по ID/корреляции с timeout; отсутствие записи сразу после HTTP-ответа само по себе не ошибка |

При исчерпании outbox retry событие остаётся FAILED в PostgreSQL: процессор не отправляет его автоматически в AMQP DLQ. У DLQ не задан возврат в основную очередь; по истечении TTL нельзя ожидать повторную обработку. В Notification нет проверки повторов по ID события, поэтому сообщение может сохраниться повторно

## Источники

Switch exchange/queue/DLX/DLQ: [RabbitMQConfig.java](../../../services/switch/src/main/java/com/processing/config/RabbitMQConfig.java); Logger повторно объявляет основную очередь и exchange: [RabbitMQConfig.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/config/RabbitMQConfig.java). Карточная топология: [RabbitMQConfig.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/config/RabbitMQConfig.java), [RabbitMQConfig.java](../../../services/notification-service/src/main/java/com/processing/notification/config/RabbitMQConfig.java). Producer: [LoggerClient.java](../../../services/switch/src/main/java/com/processing/service/LoggerClient.java), [OutboxEventProcessorImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxEventProcessorImpl.java). Consumers: [TransactionLogListener.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/listener/TransactionLogListener.java), [CardEventListener.java](../../../services/notification-service/src/main/java/com/processing/notification/listener/CardEventListener.java). Параметры: [application.yml](../../../services/switch/src/main/resources/application.yml), [application.properties](../../../services/card-management/src/main/resources/application.properties), [application.yaml](../../../services/transaction-logger/src/main/resources/application.yaml), [application.yml](../../../services/notification-service/src/main/resources/application.yml). Состояния outbox: [CardOutboxEventData.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/CardOutboxEventData.java), scheduler - [OutboxProcessor.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxProcessor.java)
