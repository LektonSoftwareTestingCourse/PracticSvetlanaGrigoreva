# А6 State-transition

**Чего не хватало:** не были показаны переходы карты и связь результата транзакции с жизненным циклом резерва
**Что сделано:** отделены сохраняемые статусы от вычисляемого отказа по сроку и от результата отката операции

## Card.status

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: createCard
    ACTIVE --> INACTIVE: PATCH status
    INACTIVE --> ACTIVE: PATCH status
    ACTIVE --> BLOCKED: PATCH status
    BLOCKED --> ACTIVE: PATCH status
    INACTIVE --> BLOCKED: PATCH status
    BLOCKED --> INACTIVE: PATCH status
    ACTIVE --> EXPIRED: PATCH status
    INACTIVE --> EXPIRED: PATCH status
    BLOCKED --> EXPIRED: PATCH status
    EXPIRED --> ACTIVE: PATCH status
    EXPIRED --> INACTIVE: PATCH status
    EXPIRED --> BLOCKED: PATCH status
    ACTIVE --> DELETED: DELETE
    INACTIVE --> DELETED: DELETE
    BLOCKED --> DELETED: DELETE
    EXPIRED --> DELETED: DELETE
    note right of EXPIRED
        Нет автоматического перехода по времени.
        ACTIVE с просроченным expiryDate
        даёт отказ 54 без изменения Card.status.
    end note
    note right of DELETED
        Внутренний enum; нет публичного DTO-статуса.
        Восстановление через API не заявлено.
    end note
```

PATCH подставляет переданный status без матрицы разрешённых переходов. Поэтому показаны в том числе EXPIRED → ACTIVE и INACTIVE ↔ BLOCKED, которые разрешает текущая реализация. Повторный PATCH в тот же статус не меняет логическое состояние. Мягкое удаление скрывает карту из публичного чтения; отдельного автоматического восстановления не показано

Источники: [CardStatus.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/CardStatus.java), [CardController.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/controllers/CardController.java), [PatchCardRequest.java](../../../services/common/src/main/java/com/processing/common/dto/cardmanagement/PatchCardRequest.java), [CardServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/CardServiceImpl.java) (`createCard`, `patchCard`, `deleteCard`), [Card.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/Card.java) (`withData`, `deleted`), [CardEntity.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/CardEntity.java), [AuthServiceImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java) (проверка срока)

## Логический результат транзакции

```mermaid
stateDiagram-v2
    [*] --> Processing: mti 0100
    Processing --> DECLINED: неизвестный BIN / отказ Authorization
    Processing --> APPROVED: authorize 00, резерв создан
    APPROVED --> Logged: сообщение доставлено и consumer сохранил запись
    APPROVED --> Reversal: синхронная ошибка публикации
    Reversal --> ROLLED_BACK: CMS rollback успешен
    Reversal --> CompensationFailed: rollback неуспешен
    ROLLED_BACK --> ClientDeclined96: Switch возвращает DECLINED 96
    CompensationFailed --> ClientDeclined96: Switch тоже возвращает DECLINED 96
    DECLINED --> [*]
    Logged --> [*]
    ClientDeclined96 --> [*]
    note right of Reversal
        Требуемая семантика reversal mti 0400.
        В реализации - HTTP rollback без поля MTI.
        Нет триггера по отсутствию confirm за 2 s.
    end note
    note right of ROLLED_BACK
        Логическое состояние операции,
        не значение TransactionStatus.
    end note
```

Processing, Logged, Reversal, ROLLED_BACK и CompensationFailed здесь - аналитические состояния, а не дополнительные значения enum. `TransactionStatus` в [TransactionStatus.java](../../../services/common/src/main/java/com/processing/common/dto/transactionlogger/TransactionStatus.java) содержит только APPROVED/DECLINED. Уже опубликованная запись APPROVED автоматически не переписывается в ROLLED_BACK; после send и потери ACK возможна неоднозначность доставки. Источники ветвей: [RouteService.java](../../../services/switch/src/main/java/com/processing/service/RouteService.java), [LoggerClient.java](../../../services/switch/src/main/java/com/processing/service/LoggerClient.java), [AuthorizationClient.java](../../../services/switch/src/main/java/com/processing/service/AuthorizationClient.java), [AuthorizationResponse.java](../../../services/common/src/main/java/com/processing/common/dto/authorization/AuthorizationResponse.java)

## Сохраняемый статус Reservation

```mermaid
stateDiagram-v2
    [*] --> RESERVED: reserve сохраняет удержание и уменьшает баланс
    RESERVED --> ROLLED_BACK: rollback сохраняет возврат и увеличивает баланс
    ROLLED_BACK --> ROLLED_BACK: повторный rollback отклонён, баланс неизменен
```

Источники: [ReservationStatus.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/ReservationStatus.java), [Reservation.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/Reservation.java) (`startRollback`, `rolledBack`), [Card.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/models/Card.java) (`withReservation`, `withRollback`), [CardServiceImpl.java](../../../services/card-management/src/main/java/com/processing/cardmanagement/services/CardServiceImpl.java). Повторный rollback - отказ, не повторное зачисление. В [AuthServiceImpl.java](../../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java) метод `rollback` делегирует CMS и не уменьшает счётчики `limit_usage`; их восстановление требует отдельного требования и проверки
