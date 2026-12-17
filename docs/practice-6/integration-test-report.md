# Практика 6. Интеграционное тестирование с PostgreSQL и RabbitMQ

Для запуска из корня репозитория нужны JDK 21, Maven и работающий Docker.

```shell
mvn -B -ntp -f services/pom.xml -Pintegration-tests verify
```

Профиль собирает `common` и четыре сервиса. Maven Failsafe запускает восемь тестов в трёх классах `*IT`. В [задании CI](../../.github/workflows/integration-tests.yml) оба прогона выполняются на одном и том же раннере.

Локально выполнены два последовательных запуска без ручной очистки. В каждом прошли все 8 тестов без ошибок и пропусков. Первый запуск занял 2 мин 20 с, второй — 2 мин 17 с.

## 1. Граница уровней

В практике 4 [AuthServiceImplTest](../../services/authorization/src/test/java/com/processing/authorization/services/AuthServiceImplTest.java) проверяет решение об авторизации, причину отказа и вызов резервирования. В успешном сценарии Mockito возвращает `1` из `upsertLimitUsage`. Такой тест пройдёт даже при ошибке в SQL, потому что PostgreSQL запрос не получает.

В практике 6 [LimitUsageRepositoryIT](../../services/authorization/src/test/java/com/processing/authorization/repositories/LimitUsageRepositoryIT.java) выполняет запрос на PostgreSQL 16. Тест проверяет число изменённых строк, затем читает сохранённые значения в другой транзакции. [CardRepositoryIT](../../services/card-management/src/test/java/com/processing/cardmanagement/repositories/CardRepositoryIT.java) проверяет преобразование доменной модели `Card` в запись БД и обратно через реальный адаптер. [TransactionFlowIT](../../services/transaction-logger/src/test/java/com/processing/transactionlogger/TransactionFlowIT.java) проверяет общий результат работы сервисов и доставку сообщений.

### Почему H2 это не поймала бы

Для локального сравнения использовалась H2 2.3.232 с отключённым Flyway, `H2Dialect` и `ddl-auto=create-drop`. Сохранение и чтение карты прошли. Вторую активную карту с тем же PAN адаптер отклонил с `PanCollisionException`, как и на PostgreSQL. Но ту же ошибку H2 вернула и для PAN карты со статусом `DELETED`. Hibernate создал по аннотациям сущности безусловное ограничение уникальности. Отдельная попытка создать частичный индекс с условием `WHERE status != 'DELETED'` завершилась синтаксической ошибкой на `WHERE`. Поэтому первые две проверки на H2 не выявили бы расхождение со схемой V5.8. На PostgreSQL повторное использование PAN удалённой карты прошло.

## 2. Persistence-checklist

| Проверка | Как проверяется |
| --- | --- |
| Round-trip | `shouldCreateAndFindCard` сопоставляет все поля прочитанной карты с исходными, включая UUID, срок действия, суммы и время создания. |
| Целостность | `shouldRejectDuplicateActivePan` проверяет исключение и сохранность исходной карты. `shouldReusePanOfDeletedCard` проверяет, что по тому же PAN читается новая активная карта с другим UUID. |
| Миграции | В пустом PostgreSQL для Card Management Flyway применяет все восемь миграций V5.1–V5.8. Hibernate валидирует схему при старте контекста. |
| Диалектный SQL | При дневном лимите 100 первый upsert на 60 вставляет строку. Повторный на 40 доводит обе суммы до 100 в одной строке. В отдельном тесте после 60 запрос на 41 возвращает 0, обе суммы остаются равны 60. |
| Транзакционность | В тестах репозиториев отключена общая транзакция `@DataJpaTest`. Подготовка, действие и чтение выполняются отдельными вызовами `TransactionTemplate`. Ошибка вставки дубликата откатывает только эту вставку. |

В Authorization таблицу `limit_usage` и ограничение уникальности по `(pan, usage_date)` создаёт Hibernate с `ddl-auto: update`. Flyway управляет только последовательностью `rrn_seq`. Здесь проверяется совместимость сущности с нативным `INSERT ... ON CONFLICT ... DO UPDATE`.

## 3. Изоляция

Каждый класс получает собственный статический контейнер PostgreSQL. В `TransactionFlowIT` два теста используют один комплект контейнеров на класс, включая RabbitMQ, WireMock и четыре сервиса. Сервисы работают в изолированной сети и используют разные таблицы одной тестовой БД. Случайные порты позволяют запускать тесты при работающем локальном стеке.

Перед каждым тестом `@BeforeEach` выполняет `TRUNCATE ... RESTART IDENTITY CASCADE` для изменяемых таблиц. Справочник BIN из миграции V5.2 сохраняется. В тестах с брокером дополнительно очищаются очереди и журнал запросов WireMock. Так результат не зависит от того, успел ли предыдущий тест завершиться.

Для репозиториев PAN генерируется заново. В сквозной проверке PAN возвращает API создания карты. Тест генерирует шестизначный STAN и задаёт случайное начальное значение `rrn_seq`. RRN формирует Authorization. Для валидного сообщения после ошибки генерируются отдельные PAN, STAN и RRN. Awaitility проверяет асинхронные эффекты каждые 100 мс в течение максимум 5 секунд.

## 4. Цепочка одобренной транзакции

```mermaid
flowchart LR
    T[Тест] -->|POST /api/internal/route| S[Switch]
    S -->|POST /api/internal/authorize| A[Authorization]
    A -->|Чтение карты и резерв| C[Card Management]
    A --> B["BIN-lookup · unmanaged · WireMock"]
    S --> M["Merchant Acquirer · unmanaged · WireMock"]
    S -->|transaction.log| Q["RabbitMQ · managed"]
    Q -->|transaction-log| L[Transaction Logger]
    A -->|limit_usage| P["PostgreSQL · managed"]
    C -->|cards, reservations| P
    L -->|transactions| P
```

Согласно [ТЗ Switch](../../tz/03-switch.md) и [ТЗ Authorization](../../tz/04-authorization.md), вход Switch — `POST /api/internal/route`. Именно Switch вызывает `POST /api/internal/authorize`. Входной DTO не содержит RRN, поэтому тест берёт его из ответа `APPROVED` и сопоставляет с резервом и записью журнала.

Тест создаёт активную карту через `POST /api/cards` с балансом 25 000, дневным лимитом 10 000 и месячным 50 000 копеек. После оплаты на 1 200 копеек проверяются обе суммы в `limit_usage`, резерв `RESERVED` на 1 200 и запись `APPROVED` в `transactions` с теми же RRN, STAN, PAN и суммой. Проверяются обращение к BIN-lookup и комиссия 5 копеек из [ответа WireMock](../../services/transaction-logger/src/test/resources/wiremock/mappings.json).

### Ошибочное сообщение и DLQ

Switch объявляет DLX и очередь `transaction-log-dlq` с TTL 60 секунд. Тест отправляет битый JSON в `smp.transactions` с ключом `transaction.log` и сразу начинает проверку DLQ. Он сверяет тело сообщения и поля `x-death` — исходная очередь `transaction-log`, причина `rejected`, число отклонений 1. Основная очередь должна быть пуста. Затем тест публикует валидный `TransactionRequest` тем же способом, что и Switch, и дожидается записи в PostgreSQL. Это подтверждает, что слушатель продолжает обрабатывать сообщения.
