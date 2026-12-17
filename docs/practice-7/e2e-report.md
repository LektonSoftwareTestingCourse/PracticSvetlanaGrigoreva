# E2E-отчёт: СМП

## 1. Summary

| Всего сценариев | Пройдено (обычная сборка) | Упало (сборка с дефектами) | Оформлено баг-репортов |
|---:|---:|---:|---:|
| 5 | 5 | 3 | 4 |

[Набор TestNG](../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java) · [Джоб `e2e-tests`](../../.github/workflows/e2e-tests.yml). GitHub Actions не запускался. Результаты получены локально.

Обычная сборка прошла два запуска подряд и проверку в порядке SC-004 → SC-001 → SC-002 → SC-003 → SC-005. После возврата с `practice-7-bugs` прошли 5 из 5 тестов.

## 2. Сценарии

Каждый тест создаёт свою карту через Gateway. Тело `POST /api/cards` для всех сценариев, кроме SC-003, приведено ниже. В SC-003 дневной лимит равен 1 000.

```json
{"bin":"400000","cardholderName":"SVETLANA GRIGOREVA","currencyCode":"643","initialBalance":10000,"dailyLimit":50000,"monthlyLimit":500000}
```

Начальное состояние — HTTP 201, карта `ACTIVE`, баланс 10 000. Для покупки используется `POST /api/transactions`. Тест подставляет PAN созданной карты, сумму сценария, новый шестизначный `stan`, `terminalId` из префикса `T7` и `stan`, текущее время UTC. Ниже показан запрос SC-001.

```json
{
  "mti":"0100", "stan":"076623", "pan":"4000009264148548", "processingCode":"000000",
  "amount":1500, "currencyCode":"643", "transmissionDateTime":"2026-12-17T20:51:34Z",
  "terminalId":"T7076623", "merchantId":"MERCH0000000001", "mcc":"5411", "acquirerId":"ACQ001"
}
```

Баланс проверяется через `GET /api/cards/{pan}`, резервы и лимиты — в PostgreSQL. В течение 5 секунд Awaitility ожидает запись в `GET /api/transactions/search?stan={stan}&pan={pan}`. Сверяются идентификаторы, сумма, эмитент, статус, коды и причина отказа. Уведомления проверяются в `card_notifications` по данным операции.

### SC-001: Покупка APPROVED

Обычная сборка — **PASS**. Сборка с дефектами — **PASS**.

1. Оплатить 1 500. Ожидается HTTP 200, `APPROVED/00`, 12 цифр в `rrn` и 6 символов в `authCode`.
2. Проверить баланс 8 500 и резерв `RESERVED` на 1 500.
3. Найти одну одобренную операцию в Logger и событие `CardServiceReserveEvent`.

### SC-002: Недостаточно средств

Обычная сборка — **PASS**. Сборка с дефектами — **FAIL**.

1. Оплатить 10 001 при балансе 10 000. Ожидается HTTP 200, `DECLINED/51`, `INSUFFICIENT_FUNDS`, пустые `rrn` и `authCode`.
2. Проверить баланс 10 000 и отсутствие резерва.
3. Найти отказ в Logger и проверить отсутствие уведомления о резерве.

### SC-003: Превышен дневной лимит

Обычная сборка — **PASS**. Сборка с дефектами — **FAIL**.

1. Проверить отсутствие строк в `limit_usage` для новой карты. Оплатить 1 500 при лимите 1 000. Ожидается HTTP 200, `DECLINED/61`, `EXCEEDS_AMOUNT_LIMIT`, пустые `rrn` и `authCode`.
2. Проверить баланс 10 000, отсутствие резерва и строк с дневным и месячным расходом.
3. Найти отказ в Logger и проверить отсутствие уведомления о резерве.

### SC-004: Возврат и повтор по тому же rrn

Обычная сборка — **PASS**. Сборка с дефектами — **FAIL**.

1. Оплатить 2 000, проверить `APPROVED/00`, `rrn`, `authCode`, резерв и баланс 8 000. Дважды отправить `POST /api/cards/{pan}/rollback` с одинаковыми `rrn`, `pan` и `amount=2000`. Ожидаются HTTP 200 и HTTP 409.
2. После каждого возврата проверить баланс 10 000. У резерва должен быть статус `ROLLED_BACK`, в `reservation_rollbacks` — одна запись.
3. Проверить исходную покупку в Logger и события `CardServiceReserveEvent` и `CardServiceRollbackEvent`.

### SC-005: Недоступность Bin Lookup

Обычная сборка — **PASS**. Сборка с дефектами — **PASS**.

1. Остановить контейнер Bin Lookup, убедиться, что он остановлен, и оплатить 500. По [ТЗ Authorization, § 2](../../tz/04-authorization.md) Switch определяет эмитента по BIN. Ожидается `APPROVED/00` с `rrn` и `authCode`.
2. Проверить баланс 9 500 и резерв 500.
3. Проверить операцию с `issuerId=ISS001` в Logger и уведомление о резерве. В `finally` запустить Bin Lookup и дождаться `healthy`.

## 3. Прогон против сборки с дефектами

17.12.2026, JDK 21, Maven 3.9.9. Обычная сборка — `origin/main` на `0607b7e`. В [файле курса](../../docker-compose.practice-7-bugs.yml) для Authorization, Card Management и Switch задан тег `practice-7-bugs`. Прогоны выполнены в отдельном проекте Docker Compose с Gateway на порту 18080 и PostgreSQL на 15432. Между сборками удалялся том тестовой БД. Все 12 контейнеров прошли health-check.

На сборке с дефектами трижды упали SC-002, SC-003 и SC-004. SC-001 и SC-005 прошли. В SC-003 отдельно проверены состояние лимитов и доставка события в Logger.

| Проверка | Сценарий | Звено | Ожидали | Получили |
|---|---|---|---|---|
| Недостаточно средств | SC-002 | Данные | Баланс 10 000, резервов нет | Баланс −1, резерв 10 001 при ответе `51` (BR-001) |
| Расход лимитов | SC-003 | Данные | Нет строк в `limit_usage` | Дневной и месячный расход по 1 500 (BR-002) |
| Регистрация отказа | SC-003 | Асинхронный след | Один отказ в Logger за 5 с | Ноль записей (BR-003) |
| Повторный возврат | SC-004 | Ответ, данные, асинхронный след | HTTP 409, баланс 10 000, один возврат | HTTP 200, баланс 12 000, два возврата и два уведомления (BR-004) |

## 4. Баг-репорты

Начальное состояние для каждого воспроизведения — готовый стенд `practice-7-bugs` и новая карта. Параметры запросов приведены в разделе 2. Время операций указано в UTC за 17.12.2026. Снимки относятся к третьему прогону.

### BR-001: При отказе 51 система резервирует сумму покупки и уводит баланс в минус

- **Шаги.**
  1. На готовом стенде `practice-7-bugs` создать карту через `POST /api/cards` по образцу из раздела 2. Задать баланс 10 000, дневной лимит 50 000 и месячный 500 000. **Ожидается** HTTP 201, статус `ACTIVE`, `availableBalance=10000` и новый PAN.
  2. Отправить через Gateway `POST /api/transactions` на 10 001 с полученным PAN, новым `stan` и `terminalId` по образцу из раздела 2. **Ожидается** HTTP 200, `DECLINED/51`, причина `INSUFFICIENT_FUNDS`, поля `rrn` и `authCode` равны `null`.
  3. Запросить `GET /api/cards/{pan}` и выбрать строки `reservations` по PAN. **Ожидается** баланс 10 000 и ноль резервов.
  4. В течение 5 секунд опрашивать `GET /api/transactions/search?stan={stan}&pan={pan}` и проверить `card_notifications` по PAN. **Ожидается** одна запись `DECLINED` с причиной `INSUFFICIENT_FUNDS`. Событие `CardServiceReserveEvent` для этой карты должно отсутствовать.

- **Ожидалось.** По [ТЗ Authorization, § 2, шаги 6–7](../../tz/04-authorization.md) недостаток средств приводит к отказу `51`. Баланс остаётся 10 000, резерв отсутствует.
- **Получено.** В 20:51:33 Gateway вернул HTTP 200 и отказ `51`. Баланс стал −1. В БД создан резерв 10 001.
- **Доказательства.** Ответ Gateway и снимок данных для PAN `4000009795064487`, терминала `T7076622` приведены ниже. В Logger есть отказ, в Notification Service — событие резерва.

```json
{"mti":"0100","stan":"076622","rrn":null,"authCode":null,"responseCode":"51","status":"DECLINED","declineReason":"INSUFFICIENT_FUNDS","processingTimeMs":52}
```

```text
cards                pan=4000009795064487  available_balance=-1
reservations         rrn=635100000009  status=RESERVED  reservation_amount=10001
transactions         stan=076622  status=DECLINED  decline_reason=INSUFFICIENT_FUNDS  rrn=NULL
card_notifications   CardServiceReserveEvent  rrn=635100000009  amount=10001
TransactionLogListener  20:51:33  Received TX 076622 from queue
```

- **Severity.** Критическая. Клиент получает отказ и теряет доступ к деньгам, баланс становится отрицательным.
- **Priority.** Наивысший. Блокирует выпуск до исправления и сверки резервов по отклонённым операциям.
- **Связи.** SC-002, требование об отсутствии резерва при недостатке средств.
- **Воспроизводимость.** 3 из 3, `stan` 986487, 682765, 076622.

### BR-002: При отказе 61 отклонённая сумма увеличивает дневной и месячный расход

- **Шаги.**
  1. На готовом стенде `practice-7-bugs` создать карту через `POST /api/cards` по образцу из раздела 2. Задать баланс 10 000, дневной лимит 1 000 и месячный 500 000. **Ожидается** HTTP 201, статус `ACTIVE`, `availableBalance=10000` и новый PAN.
  2. До покупки выбрать строки `limit_usage` по PAN. **Ожидается** ноль строк, дневной и месячный расход равны нулю.
  3. Отправить через Gateway `POST /api/transactions` на 1 500 с полученным PAN, новым `stan` и `terminalId` по образцу из раздела 2. **Ожидается** HTTP 200, `DECLINED/61`, причина `EXCEEDS_AMOUNT_LIMIT`, поля `rrn` и `authCode` равны `null`.
  4. Повторно проверить `limit_usage` по PAN и запросить `GET /api/cards/{pan}`. **Ожидается** ноль строк в `limit_usage`. Оба счётчика остаются нулевыми, баланс равен 10 000.

- **Ожидалось.** По [ТЗ Authorization, § 2 и § 4](../../tz/04-authorization.md) расход складывается из одобренных операций. При отказе `61` расход по обоим лимитам остаётся нулевым.
- **Получено.** В 20:51:28 Gateway вернул HTTP 200 и отказ `61`. Баланс остался 10 000, но в `limit_usage` появилась строка с расходом 1 500 по каждому лимиту.
- **Доказательства.** Ответ, данные PostgreSQL и след для терминала `T7076621` приведены ниже. Отсутствие записи в Logger разобрано отдельно в BR-003.

```json
{"mti":"0100","stan":"076621","rrn":null,"authCode":null,"responseCode":"61","status":"DECLINED","declineReason":"EXCEEDS_AMOUNT_LIMIT","processingTimeMs":17}
```

```text
cards         pan=4000009226523705  available_balance=10000  daily_limit=1000
limit_usage   до запроса 0 строк
limit_usage   pan=4000009226523705  usage_date=2026-12-17  daily_amount=1500.00  monthly_amount=1500.00
reservations  0 строк
Switch        20:51:28  TX 076621 | BIN=400000 → ISS001 | Status=DECLINED | 75ms
Logger        {"total":0,"transactions":[]}
```

- **Severity.** Высокая. Отклонённая покупка исчерпывает дневной лимит и уменьшает доступный месячный лимит. Следующие покупки могут получить необоснованный отказ.
- **Priority.** Высокий. Исправить до выпуска, чтобы ошибочные суммы не накапливались в течение расчётного периода.
- **Связи.** SC-003, требование о неизменности счётчиков при превышении лимита.
- **Воспроизводимость.** 3 из 3, `stan` 986486, 682764, 076621.

### BR-003: Отказ 61 отсутствует в журнале транзакций спустя 5 секунд

- **Шаги.**
  1. На готовом стенде `practice-7-bugs` создать карту через `POST /api/cards` по образцу из раздела 2. Задать баланс 10 000, дневной лимит 1 000 и месячный 500 000. **Ожидается** HTTP 201, статус `ACTIVE`, `availableBalance=10000` и новый PAN.
  2. Отправить через Gateway `POST /api/transactions` на 1 500 с полученным PAN, новым `stan` и `terminalId` по образцу из раздела 2. **Ожидается** HTTP 200, `DECLINED/61`, причина `EXCEEDS_AMOUNT_LIMIT`, поля `rrn` и `authCode` равны `null`.
  3. В течение 5 секунд опрашивать `GET /api/transactions/search?stan={stan}&pan={pan}`. **Ожидается** HTTP 200, `total=1`, запись с теми же PAN и `stan`, статусом `DECLINED` и причиной `EXCEEDS_AMOUNT_LIMIT`.
  4. Сверить `transactions` по PAN и `stan` с логами Switch и Transaction Logger. **Ожидается** одна строка отказа в БД. В логах Switch и потребителя должны быть записи о публикации и получении операции с этим `stan`.

- **Ожидалось.** [ТЗ Switch, § 2–3](../../tz/03-switch.md) и [ТЗ Transaction Logger, § 2](../../tz/08-transaction-logger.md) предусматривают передачу и сохранение транзакции после ответа Authorization. По условию практики за 5 секунд должна появиться одна запись `DECLINED` с причиной `EXCEEDS_AMOUNT_LIMIT`.
- **Получено.** Для той же операции, что в BR-002, Gateway вернул HTTP 200 и `DECLINED/61`. Поиск остался пустым и после таймаута, в БД транзакции нет.
- **Доказательства.** Для `stan=076621` в Switch есть решение об отказе, в логе потребителя отсутствует `Received TX 076621`. Соседние операции получены. Ниже приведены тело ответа Gateway, результат поиска и записи журналов.

```json
{"mti":"0100","stan":"076621","rrn":null,"authCode":null,"responseCode":"61","status":"DECLINED","declineReason":"EXCEEDS_AMOUNT_LIMIT","processingTimeMs":17}
```

```text
GET /api/transactions/search?stan=076621&pan=4000009226523705
HTTP 200  {"total":0,"transactions":[]}
transactions  count(*) WHERE stan='076621' = 0
20:51:20  TransactionLogListener  Received TX 076620 from queue
20:51:28  Switch  TX 076621 | BIN=400000 → ISS001 | Status=DECLINED | 75ms
20:51:33  TransactionLogListener  Received TX 076622 from queue
```

- **Severity.** Высокая. История операций неполная. Поддержка не видит отказ клиента, статистика отказов занижена.
- **Priority.** Высокий. Исправить до выпуска, поскольку при каждой новой операции с кодом `61` теряется запись для последующей сверки.
- **Связи.** SC-003, требование о регистрации всех транзакций, включая отказы.
- **Воспроизводимость.** 3 из 3, `stan` 986486, 682764, 076621.

### BR-004: Повторный rollback с тем же rrn зачисляет сумму второй раз

- **Шаги.**
  1. На готовом стенде `practice-7-bugs` создать карту через `POST /api/cards` по образцу из раздела 2. Задать баланс 10 000, дневной лимит 50 000 и месячный 500 000. **Ожидается** HTTP 201, статус `ACTIVE`, `availableBalance=10000` и новый PAN.
  2. Отправить `POST /api/transactions` на 2 000 с полученным PAN, новым `stan` и `terminalId`. Сохранить `rrn`, запросить `GET /api/cards/{pan}`. **Ожидается** HTTP 200, `APPROVED/00`, заполненные `rrn` и `authCode`, баланс 8 000.
  3. Отправить `POST /api/cards/{pan}/rollback` с телом `{"rrn":"635100000011","pan":"4000009186487339","amount":2000}`, подставив свои PAN и `rrn`. **Ожидается** HTTP 200 и баланс 10 000 в ответе и при чтении карты.
  4. Повторить тот же запрос без изменений и запросить `GET /api/cards/{pan}`. **Ожидается** HTTP 409, `RollbackAlreadySatisfiedException` и баланс 10 000.
  5. Проверить `reservations`, `reservation_rollbacks` и `card_notifications` по PAN и `rrn`. Найти покупку через `GET /api/transactions/search?stan={stan}&pan={pan}`. **Ожидается** статус резерва `ROLLED_BACK`, одна запись возврата на 2 000, одно событие `CardServiceRollbackEvent` и одна исходная покупка `APPROVED` в Logger.

- **Ожидалось.** По [OpenAPI, операция rollbackFunds](../../docs/api/openapi.yaml#L369) первый возврат даёт HTTP 200, повторный — HTTP 409. Баланс остаётся 10 000, возврат один.
- **Получено.** Оба запроса вернули HTTP 200. После первого баланс равнялся 10 000, после второго — 12 000. Для одного резерва зарегистрированы два возврата по 2 000.
- **Доказательства.** Покупка в 20:51:34 с терминала `T7076624`. Ниже приведены ответ на покупку, тело повторного возврата и снимок данных.

```json
{"mti":"0100","stan":"076624","rrn":"635100000011","authCode":"X823IC","responseCode":"00","status":"APPROVED","declineReason":null,"processingTimeMs":83}
```

```json
{"id":"d91db59f-82fc-41a2-82eb-6bb505e2c42b","pan":"4000009186487339","bin":"400000","cardholderName":"SVETLANA GRIGOREVA","expiryDate":"2029-12","status":"ACTIVE","currencyCode":"643","dailyLimit":50000,"monthlyLimit":500000,"availableBalance":12000,"issuerId":"ISS001","createdAt":"2026-12-17T20:51:34.874155Z"}
```

```text
cards                  pan=4000009186487339  available_balance=12000
reservations           rrn=635100000011  status=ROLLED_BACK  reservation_amount=2000
reservation_rollbacks  id=a9e6fe57-eb8f-4c14-85a5-02d471a83a8b  rrn=635100000011  rollback_amount=2000
reservation_rollbacks  id=a6dc1783-e036-4920-a683-102aec5468b4  rrn=635100000011  rollback_amount=2000
transactions           stan=076624  rrn=635100000011  status=APPROVED  amount=2000
TransactionLogListener 20:51:35  Received TX 076624 from queue
card_notifications     CardServiceRollbackEvent  pan=4000009186487339  rrn=635100000011  amount=2000  count=2
```

- **Severity.** Критическая. Один повтор даёт клиенту 2 000 сверх исходного баланса, создавая прямой финансовый убыток.
- **Priority.** Наивысший. Блокирует выпуск, поскольку обычный повтор запроса после потери ответа может привести к двойному зачислению.
- **Связи.** SC-004, требование однократного возврата по `rrn`.
- **Воспроизводимость.** 3 из 3, `rrn` 635100000003, 635100000007, 635100000011.
