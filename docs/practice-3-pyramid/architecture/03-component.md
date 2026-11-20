# А3 C4 Level 3 - Component

**Чего не хватало:** отсутствовали компоненты Authorization и Card Management
**Что сделано:** показаны контроллеры, бизнес-логика, HTTP-клиенты, persistence-адаптеры и отдельный outbox-процессор

## Authorization

```mermaid
flowchart LR
    subgraph authorization["Authorization - граница сервиса"]
        AC["AuthControllerImpl"]
        AS["AuthServiceImpl<br/>authorize, rollback"]
        CC["CardManagementClientImpl"]
        BC["BinLookupClient"]
        LUR["LimitUsageRepository<br/>native SQL + sequence"]
        EV["AuthorizationEventNotifierImpl<br/>локальные события / логи"]
        AC -->|"Java: authorize / rollback"| AS
        AS --> CC
        AS --> BC
        AS --> LUR
        AS --> EV
    end
    CC -->|"sync HTTP GET /api/cards/{pan}<br/>POST reserve / rollback"| CMS["Card Management"]
    BC -->|"sync HTTP GET /api/bin/{bin}"| BIN["BIN API"]
    LUR -->|"sync JPA/JDBC"| DB[("PostgreSQL<br/>limit_usage, rrn_seq")]
```

Подтверждение: [AuthControllerImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/controller/AuthControllerImpl.java), [AuthServiceImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java), [CardManagementClientImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/client/CardManagementClientImpl.java), [BinLookupClient.java](../../../services/authorization/src/main/java/com/processing/authorization/client/BinLookupClient.java), [LimitUsageRepository.java](../../../services/authorization/src/main/java/com/processing/authorization/repositories/LimitUsageRepository.java). Локальные Java-события вызываются синхронно внутри процесса: [AuthorizationEventNotifierImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/events/AuthorizationEventNotifierImpl.java)

## Card Management

```mermaid
flowchart TB
    subgraph cms["Card Management - граница сервиса"]
        CT["CardController + REST/status mappers"]
        CS["CardServiceImpl"]
        PG["PanGenerator / LuhnValidator"]
        BI["BinIssuerServiceImpl"]
        TX["TransactionRunnerImpl"]
        CR["CardRepository → CardRepositoryPersistenceAdapter → CardJpaRepository"]
        RR["ReservationRepository + ReservationRollbackRepository<br/>persistence adapters → JPA"]
        EN["CardEventNotifierImpl"]
        OP["OutboxEventProcessorImpl<br/>save / processSingleEvent"]
        SC["OutboxProcessor<br/>Scheduled: findPending"]
        OR["OutboxRepository → OutboxJpaAdapter → OutboxEventJpaRepository"]
        CT --> CS
        CS --> PG
        CS --> BI
        CS --> TX
        CS --> CR
        CS --> RR
        CS --> EN
        EN -->|"CardOutboxEvent: save PENDING"| OP
        OP --> OR
        SC --> OR
        SC -->|"каждые 1000 ms по умолчанию"| OP
    end
    CR -->|"sync JPA/JDBC"| DB[("PostgreSQL")]
    RR -->|"sync JPA/JDBC"| DB
    OR -->|"sync JPA/JDBC"| DB
    BI -->|"sync JPA/JDBC: bin_issuers"| DB
    OP -.->|"async AMQP: smp.card-events / card.EventClass"| MQ["RabbitMQ"]
```

Подтверждение: [CardController.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/controllers/CardController.java), [CardServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/CardServiceImpl.java), [AppConfig.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/configuration/AppConfig.java) (сборка реализаций), [CardJpaRepository.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/CardJpaRepository.java) (пессимистическая блокировка), [TransactionRunnerImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/TransactionRunnerImpl.java), [CardEventNotifierImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/events/CardEventNotifierImpl.java), [OutboxProcessor.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxProcessor.java), [OutboxEventProcessorImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/OutboxEventProcessorImpl.java), [application.properties](../../../services/card-management/src/main/resources/application.properties), [RabbitMQConfig.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/config/RabbitMQConfig.java)

Источники цепочек репозиториев: [CardRepositoryPersistenceAdapter.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/CardRepositoryPersistenceAdapter.java), [ReservationRepositoryPersistenceAdapter.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/ReservationRepositoryPersistenceAdapter.java), [ReservationRollbackRepositoryPersistenceAdapter.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/ReservationRollbackRepositoryPersistenceAdapter.java), [OutboxJpaAdapter.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/repositories/OutboxJpaAdapter.java), [BinIssuerServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/BinIssuerServiceImpl.java). Внутри границ сервиса сплошные стрелки без протокола обозначают синхронный Java-вызов

## Выбор уровня тестирования

| Объект | Минимальный достаточный уровень и двойники |
|---|---|
| Проверка статуса, срока, приоритет баланса | unit `AuthServiceImpl`; mock CMS/BIN/repository/notifier |
| Выбор issuer по BIN | unit `RoutingService`; фиксированная таблица конфигурации |
| Расчёт баланса, переход резерва | unit моделей `Card`, `Reservation`; без Spring и БД |
| REST-валидация и коды | api контроллер/фильтр, бизнес-сервис подменён |
| UPSERT лимитов, блокировка резерва | integration с PostgreSQL; mock репозитория не проверяет SQL/lock |
| Outbox retry и смена статуса | unit процессора с mock RabbitTemplate и repository |
| Сохранение outbox и доставка в Notification | integration CMS + PostgreSQL + RabbitMQ + consumer |

`processSingleEvent` помечает событие PROCESSED после возврата `convertAndSend`; уведомление в этот момент может ещё не сохраниться. Реальная доставка и сценарии потери ACK проверяются отдельно. Метод `createCard` не обёрнут в `transactionRunner`, поэтому сохранение карты и outbox в одной транзакции требует отдельной проверки
