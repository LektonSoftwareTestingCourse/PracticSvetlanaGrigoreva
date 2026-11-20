# А2 C4 Level 2 - Container

**Чего не хватало:** [architecture-diagram.puml](../../../docs/architecture-diagram.puml) и [architecture.md](../../../docs/architecture.md) не дают полной проверенной разметки синхронности и outbox
**Что сделано:** показаны все 12 контейнеров базового контура, SQL-связи и два AMQP-пути. Сплошные линии - sync HTTP/JDBC либо явно подписанный WS; пунктирные - async AMQP

```mermaid
flowchart TB
    subgraph drivers["Эмуляторы внешних участников"]
        T["Terminal Simulator"]
        M["Merchant Acquirer"]
        B["BIN Lookup"]
    end
    subgraph core["СМП"]
        D["Dashboard<br/>React + nginx"]
        G["Gateway<br/>Spring Cloud Gateway"]
        S["Switch"]
        A["Authorization"]
        C["Card Management<br/>карты, резерв, outbox"]
        L["Transaction Logger"]
        N["Notification Service"]
        P[("PostgreSQL")]
        R["RabbitMQ"]
    end
    T -->|"sync HTTP: transactions"| G
    T -->|"sync HTTP: cards, напрямую CARD_MGMT_URL"| C
    M -->|"sync HTTP: transactions, cards"| G
    D -->|"sync HTTP /api/"| G
    D -->|"WebSocket /ws/ - отдельный канал обновлений"| L
    G -->|"sync HTTP: route, health, docs"| S
    G -->|"sync HTTP: cards"| C
    G -->|"sync HTTP: журнал и статистика"| L
    G -->|"sync HTTP: управление симуляцией"| T
    G -->|"sync HTTP: управление симуляцией"| M
    G -->|"sync HTTP: health"| A
    S -->|"sync HTTP: authorize, rollback"| A
    S -->|"sync HTTP: fee"| M
    A -->|"sync HTTP: GET, reserve, rollback"| C
    A -->|"sync HTTP: BIN enrichment"| B
    A -->|"sync JDBC/JPA: limit_usage, rrn_seq"| P
    C -->|"sync JDBC/JPA: cards, reservations, rollbacks, outbox"| P
    M -->|"sync JDBC/JPA: merchants, terminals, fees"| P
    L -->|"sync JDBC/JPA: transactions"| P
    N -->|"sync JDBC/JPA: notifications"| P
    S -.->|"async AMQP: smp.transactions / transaction.log"| R
    R -.->|"async AMQP: transaction-log"| L
    C -.->|"async AMQP: outbox → smp.card-events / card.*"| R
    R -.->|"async AMQP: card-notifications"| N
```

## Сверка состава и портов

Порты хоста приведены по [.env.example](../../../.env.example) и [docker-compose.yaml](../../../docker-compose.yaml); переменные окружения могут их переопределить. Java-сервисы в Compose слушают 8080, Dashboard - 3000

| Контейнер базового контура | Хост → контейнер |
|---|---|
| gateway | 8080 → 8080 |
| card-management | 8081 → 8080 |
| switch | 8082 → 8080 |
| authorization | 8083 → 8080 |
| merchant-acquirer | 8084 → 8080 |
| terminal-simulator | 8085-8095 → 8080, динамический выбор |
| transaction-logger | 8088 → 8080 |
| dashboard | 3000 → 3000 |
| bin-lookup | 8096 → 8080 |
| notification-service | 8097 → 8080 |
| postgres | 5432 → 5432 |
| rabbitmq | 5672 → 5672; 15672 → 15672 |

В таблице 12 строк: **10 прикладных контейнеров + PostgreSQL + RabbitMQ**.  Пять сервисов профиля `observability` не включены в диаграмму: они не участвуют в рассматриваемых платёжных сценариях. В этой версии Compose состав отличается от указанного в задании

## Подтверждение связей

| Группа | Источник |
|---|---|
| Состав, запуск, подключения к БД | [docker-compose.yaml](../../../docker-compose.yaml) |
| Терминал: транзакции через Gateway, карты напрямую из CMS | [GatewayClient.java](../../../services/terminal-simulator/src/main/java/com/processing/terminalsimulator/client/GatewayClient.java) |
| Gateway → сервисы и health | [application.yml](../../../services/gateway/src/main/resources/application.yml) |
| Dashboard → Gateway, WS → Logger | [nginx.conf](../../../services/dashboard/nginx.conf) |
| Switch → Authorization / Merchant | [RouteService.java](../../../services/switch/src/main/java/com/processing/service/RouteService.java), [AuthorizationClient.java](../../../services/switch/src/main/java/com/processing/service/AuthorizationClient.java), [MerchantAcquirerClient.java](../../../services/switch/src/main/java/com/processing/service/MerchantAcquirerClient.java) |
| Authorization → CMS / BIN / PostgreSQL | [AuthServiceImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java), [CardManagementClientImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/client/CardManagementClientImpl.java), [BinLookupClient.java](../../../services/authorization/src/main/java/com/processing/authorization/client/BinLookupClient.java), [LimitUsageRepository.java](../../../services/authorization/src/main/java/com/processing/authorization/repositories/LimitUsageRepository.java) |
| CMS → БД / outbox / брокер | [CardServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/CardServiceImpl.java), [CardJpaRepository.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/CardJpaRepository.java), [CardEventNotifierImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/events/CardEventNotifierImpl.java), [OutboxProcessor.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxProcessor.java), [OutboxEventProcessorImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxEventProcessorImpl.java), [RabbitMQConfig.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/config/RabbitMQConfig.java) |
| Switch → брокер → Logger → БД | [LoggerClient.java](../../../services/switch/src/main/java/com/processing/service/LoggerClient.java), [RabbitMQConfig.java](../../../services/switch/src/main/java/com/processing/config/RabbitMQConfig.java), [TransactionLogListener.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/listener/TransactionLogListener.java), [TransactionService.java](../../../services/transaction-logger/src/main/java/com/processing/transactionlogger/service/TransactionService.java) |
| Брокер → Notification → БД | [CardEventListener.java](../../../services/notification-service/src/main/java/com/processing/notification/listener/CardEventListener.java), [RabbitMQConfig.java](../../../services/notification-service/src/main/java/com/processing/notification/config/RabbitMQConfig.java) |

Publisher confirms включены в [application.yml](../../../services/switch/src/main/resources/application.yml), но ожидания ACK/NACK в [LoggerClient.java](../../../services/switch/src/main/java/com/processing/service/LoggerClient.java) нет. Детали очередей - в [А5](05-rabbitmq.md). SQL-проверки требуют настоящей БД, AMQP-доставка - брокера и consumer; HTTP-контракт можно проверять с заглушенными downstream-сервисами
