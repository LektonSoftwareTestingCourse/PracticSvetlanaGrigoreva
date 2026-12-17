# API-тесты СМП — отчёт

## 1. Покрытие

| Эндпоинт | Проверяемые статус-коды | Кол-во проверок | Статус |
|---|---|---|---|
| `GET /health` (Gateway) | 200, 406, 500, 503 | 6 | Пройдены |
| `POST /api/cards` | 201, 400, 404, 406, 500, 503 | 76 | Пройдены; декларативный 409 разобран в D10 |
| `GET /api/cards/{pan}` | 200, 400, 404, 406, 500, 503 | 18 | Пройдены |
| `GET /api/cards` | 200, 400, 406, 413, 500, 503 | 98 | Пройдены |
| `PATCH /api/cards/{pan}` | 200, 400, 404, 406, 500, 503 | 45 | Пройдены |
| `DELETE /api/cards/{pan}` | 204, 400, 404, 500, 503 | 11 | Пройдены |
| `POST /api/cards/{pan}/reserve` | 200, 400, 402, 404, 406, 409, 500, 503 | 37 | Пройдены |
| `POST /api/cards/{pan}/rollback` | 200, 400, 404, 406, 409, 500, 503 | 42 | Пройдены |
| `POST /api/cards/bulk-update` | 200, 400, 406, 500, 503 | 33 | Пройдены |
| `POST /api/cards/generate` | 201, 400, 404, 406, 500, 503 | 32 | Пройдены |
| `POST /api/transactions` | 200, 400, 406, 415, 429, 500, 503 | 141 | Пройдены |
| `GET /api/transactions/search` | 200, 400, 406, 500, 503 | 112 | Пройдены |
| `GET /api/transactions/export` | 200, 400, 500, 503 | 73 | Пройдены |
| `GET /api/dashboard/stats` | 200, 406, 500, 503 | 9 | Пройдены |
| `GET /api/dashboard/recent` | 200, 400, 406, 500, 503 | 26 | Пройдены |
| `GET /api/dashboard/charts` | 200, 400, 406, 500, 503 | 44 | Пройдены |
| `POST /api/simulator/terminal/run` | 200, 400, 404, 406, 413, 422, 500, 502, 503 | 47 | Пройдены |
| `POST /api/simulator/terminal/start-continuous` | 200, 400, 404, 413, 422, 500, 502, 503 | 34 | Пройдены |
| `POST /api/simulator/terminal/stop` | 200, 500, 503 | 4 | Пройдены |
| `POST /api/simulator/merchant/run` | 200, 400, 404, 406, 500, 502, 503 | 39 | Пройдены |
| `POST /api/simulator/merchant/fee` | 200, 400, 404, 406, 500, 503 | 35 | Пройдены |
| `POST /api/internal/route` (Switch) | 200, 400, 406, 415, 500 | 45 | Пройдены |
| `POST /api/internal/authorize` (Authorization) | 200, 400, 403, 404, 406, 415, 422, 500, 503 | 171 | Пройдены |
| `POST /api/internal/rollback` (Authorization) | 200, 400, 404, 406, 409, 415, 500, 503 | 48 | Пройдены |
| `POST /api/internal/log` (Logger) | 200, 201, 400, 406, 409, 500, 503 | 236 | Пройдены |
| `GET /api/bins` (CMS) | 200, 406, 500 | 3 | Пройдены |
| `GET /api/bins/{bin}` (CMS) | 200, 404, 406, 500 | 3 | Пройдены |
| `POST /api/bins` (CMS) | 201, 400, 406, 409, 500 | 32 | Пройдены |
| `DELETE /api/bins/{bin}` (CMS) | 204, 404, 500 | 2 | Пройдены |
| `GET /api/simulator/merchants` (Gateway / Merchant) | 200, 404, 406, 500 | 3 | Пройдены напрямую; Gateway — 404 (D06) |
| `GET /switch-docs` | 200, 500, 502, 503 | 4 | Пройдены |
| `GET /logger-docs` | 200, 500, 502, 503 | 4 | Пройдены |
| `GET /terminal-docs` | 200, 500, 502, 503 | 4 | Пройдены |
| `GET /merchant-docs` | 200, 500, 502, 503 | 4 | Пройдены |
| `GET /cards-docs` | 200, 500, 502, 503 | 4 | Пройдены |
| `GET /v3/api-docs` | 200, 406 | 2 | Пройдены |
| `GET /v3/api-docs.yaml` | 200, 406 | 2 | Пройдены |
| `GET /v3/api-docs/swagger-config` | 200, 406 | 2 | Пройдены |
| `GET /docs` | 200, 302 | 1 | Пройден; 302 и 200 после перехода |
| `GET /webjars/swagger-ui/index.html` | 200 | 1 | Пройден через /docs |
| `GET /actuator` | 200, 406 | 2 | Пройдены |
| `GET /actuator/health` | 200, 406, 503 | 3 | Пройдены |
| `GET /actuator/health/{*path}` | 200, 404, 406, 503 | 4 | Пройдены |
| `GET /actuator/info` | 200, 406 | 2 | Пройдены |
| `GET /actuator/metrics` | 200, 406 | 2 | Пройдены |
| `GET /actuator/metrics/{requiredMetricName}` | 200, 400, 404, 406 | 4 | Пройдены |
| `GET /actuator/prometheus` | 200, 406 | 2 | Пройдены |
| `GET /health` (CMS) | 200, 406, 500 | 3 | Пройдены |
| `GET /health` (Switch) | 200, 406, 500 | 3 | Пройдены |
| `GET /health` (Authorization) | 200, 406, 500, 503 | 4 | Пройдены |
| `GET /health` (Logger) | 200, 406, 500, 503 | 5 | Пройдены |
| `GET /health` (Terminal) | 200, 406 | 2 | Пройдены |
| `GET /health` (Merchant) | 200, 406, 500 | 3 | Пройдены |
| `GET /api/bin/{bin}` (BIN lookup) | 200, 400, 404, 406, 500 | 5 | Пройдены |

## 2. Бизнес-отказы

| Исход | Код | Причина | Путь достижения | Способ подготовки данных | Статус |
|---|---|---|---|---|---|
| Нет карты | 14 | CARD_NOT_FOUND | Карта отсутствует; CMS возвращает 400/404 при чтении или резервировании | Проверка отсутствия через GET; HTTP-заглушка CMS | Пройден |
| Карта заблокирована | 05 | CARD_BLOCKED | Статус BLOCKED; CMS возвращает 402 при чтении | Создание и PATCH карты; HTTP-заглушка | Пройден |
| Карта неактивна | 05 | CARD_INACTIVE | Статус INACTIVE | Создание и PATCH карты | Пройден |
| Карта просрочена | 54 | CARD_EXPIRED | Статус EXPIRED; дата запроса после срока активной карты | PATCH статуса; дата вычисляется по expiryDate | Пройден |
| Недостаток средств | 51 | INSUFFICIENT_FUNDS | Сумма больше баланса; CMS возвращает 402 при резервировании | Баланс 99, сумма 100; HTTP-заглушка | Пройден |
| Превышение лимита | 61 | EXCEEDS_AMOUNT_LIMIT | Превышение дневного лимита одной операцией; накопленного дневного или месячного лимита | 99 < 100; лимит 150 при двух операциях по 100 в один день или разные дни | Пройден |
| CMS недоступен | 96 | SERVICE_UNAVAILABLE | HTTP 500/503 при чтении, резервировании и возврате; HTTP 418 при чтении; транспортный сбой каждой операции | HTTP-заглушка CMS; ResourceAccessException выбранного метода клиента отдельного Authorization | Пройден |
| Ошибка резервирования | 96 | RESERVATION_FAILED | Успешное чтение карты, HTTP 409 при резервировании | HTTP-заглушка CMS | Пройден |
| Неизвестная причина | 05 | UNKNOWN_REASON | Некорректный JSON CMS; null или DELETED в статусе; исключение при чтении, резервировании и возврате | HTTP-заглушка CMS; сбой выбранного метода клиента отдельного Authorization | Пройден |
| Резервация не найдена | 14 | TRANSACTION_NOT_FOUND | Отсутствующий RRN; CMS возвращает 400/404 при возврате | Своя карта и новый RRN; HTTP-заглушка | Пройден |
| Повторный возврат | 05 | ALREADY_ROLLED_BACK | Повтор после успешного возврата; CMS возвращает 409 | Резервирование и возврат через API; HTTP-заглушка | Пройден |
| Ошибка возврата | 96 | ROLLBACK_FAILED | CMS возвращает HTTP 418 при возврате | HTTP-заглушка CMS | Пройден |
| БД Authorization недоступна | 96 | DB_UNAVAILABLE | Сбой первой попытки; сбой повтора после DuplicateKeyException или ConstraintViolationException | Последовательность исключений limitUsageRepository отдельного Authorization; проверяется ровно два вызова при retry | Пройден; HTTP 400 |

## 3. Валидация

| Поле | Правило | Классы | Границы | Кол-во проверок |
|---|---|---|---|---|
| CMS POST /api/cards: bin | Непустая строка; 6 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 5; длина 7; длина 6; 'AAAAAA' | 8 |
| CMS POST /api/cards: cardholderName | Непустая строка; A–Z, пробел, дефис, точка, апостроф | пропуск/null; пустое/пробелы; допустимые/недопустимые значения | отсутствует; null; ''; ' '; 'A'; 'IVAN IVANOV'; "O'NEIL"; 'ANNA-MARIA'; 'J. DOE'; 'ivan'; 'ИВАН'; 'IVAN1'; 'A@B' | 13 |
| CMS POST /api/cards: currencyCode | Непустая строка; Длина = 3; Только цифры | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 2; длина 4; длина 3; 'AAA' | 8 |
| CMS POST /api/cards: dailyLimit | ≥ 0; null допустим | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; -0.01; 0.01; null; отсутствует; 'NOT_A_NUMBER' | 8 |
| CMS POST /api/cards: monthlyLimit | ≥ 0; null допустим | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; -0.01; 0.01; null; отсутствует; 'NOT_A_NUMBER' | 8 |
| CMS PATCH /api/cards/{pan}: dailyLimit | ≥ 0; null допустим | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; -0.01; 0.01; null; отсутствует; 'NOT_A_NUMBER' | 8 |
| CMS PATCH /api/cards/{pan}: monthlyLimit | ≥ 0; null допустим | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; -0.01; 0.01; null; отсутствует; 'NOT_A_NUMBER' | 8 |
| CMS PATCH /api/cards/{pan}: status | Перечисление / формат JSON-типа; обязательность по DTO; ACTIVE, INACTIVE, BLOCKED, EXPIRED | допустимые/недопустимые значения; пропуск/null | 'ACTIVE'; 'INACTIVE'; 'BLOCKED'; 'EXPIRED'; 'NOT_AN_ENUM'; null; отсутствует | 7 |
| CMS PATCH /api/cards/{pan}: pan (path) | PAN: 16 цифр | короткое/точное/длинное; path-letters | длина 15; длина 16; длина 17 | 4 |
| CMS POST /api/cards/{pan}/reserve: pan (path) | PAN: 16 цифр | короткое/точное/длинное; path-letters | длина 15; длина 16; длина 17 | 4 |
| CMS POST /api/cards/{pan}/rollback: pan (path) | PAN: 16 цифр | короткое/точное/длинное; path-letters | длина 15; длина 16; длина 17 | 4 |
| CMS GET /api/cards/{pan}: pan (path) | PAN: 16 цифр | короткое/точное/длинное; path-letters | длина 15; длина 16; длина 17 | 4 |
| CMS DELETE /api/cards/{pan}: pan (path) | PAN: 16 цифр | короткое/точное/длинное; path-letters | длина 15; длина 16; длина 17 | 4 |
| CMS POST /api/cards/{pan}/reserve: rrn | Непустая строка; 12 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 11; длина 13; длина 12; 'AAAAAAAAAAAA' | 8 |
| CMS POST /api/cards/{pan}/reserve: amount | > 0 | нулевое/отрицательное/положительное; нарушение формата | -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER' | 6 |
| CMS POST /api/cards/{pan}/rollback: rrn | Непустая строка; 12 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 11; длина 13; длина 12; 'AAAAAAAAAAAA' | 8 |
| CMS POST /api/cards/{pan}/rollback: amount | Обязательное; > 0 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER'; отсутствует; null | 8 |
| CMS POST /api/cards/{pan}/rollback: pan | Непустая строка; 16 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 15; длина 17; длина 16 | 8 |
| Authorization POST /api/internal/rollback: rrn | Непустая строка; 12 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 11; длина 13; длина 12; 'AAAAAAAAAAAA' | 8 |
| Authorization POST /api/internal/rollback: amount | Обязательное; > 0 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER'; отсутствует; null | 8 |
| Authorization POST /api/internal/rollback: pan | Непустая строка; 16 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 15; длина 17; длина 16 | 8 |
| CMS POST /api/cards/bulk-update: status | Обязательное; ACTIVE, INACTIVE, BLOCKED, EXPIRED | допустимые/недопустимые значения; пропуск/null | 'ACTIVE'; 'INACTIVE'; 'BLOCKED'; 'EXPIRED'; 'NOT_AN_ENUM'; отсутствует; null | 7 |
| CMS POST /api/cards/bulk-update: bins | 6 цифр | короткое/точное/длинное; нарушение формата; empty-list; null-member | размер 1; элемент длина 5; размер 1; элемент длина 6; размер 1; элемент длина 7; размер 0; элемент —; размер 1; элемент null | 6 |
| CMS POST /api/cards/bulk-update: pans | 16 цифр | короткое/точное/длинное; нарушение формата; empty-list; null-member | размер 1; элемент длина 15; размер 1; элемент длина 16; размер 1; элемент длина 17; размер 0; элемент —; размер 1; элемент null | 6 |
| CMS POST /api/cards/bulk-update: селекторы | Задан ровно один селектор: bins или pans | no-selector; both-selectors | сочетание полей | 2 |
| CMS POST /api/cards/generate: count | ≥ 1 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; 'NOT_A_NUMBER'; отсутствует; null | 6 |
| CMS POST /api/cards/generate: bins | Непустой список; 6 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; размер 0; элемент —; размер 1; элемент длина 5; размер 1; элемент длина 6; размер 1; элемент длина 7 | 7 |
| CMS POST /api/bins: bin | 6 цифр | короткое/точное/длинное; нарушение формата | длина 5; длина 7; длина 6; 'AAAAAA' | 4 |
| CMS POST /api/bins: issuerId | 6–10 A–Z/0–9; не действует (D18) | короткое/точное/длинное; format-abcdef; format-ABC@12; format- | длина 5; длина 6; длина 10; длина 11; 'abcdef'; 'ABC@12'; '' | 7 |
| Authorization POST /api/internal/authorize: mti | Непустая строка; Длина = 4 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 3; длина 5; длина 4; 'AAAA' | 8 |
| Authorization POST /api/internal/authorize: stan | Непустая строка; Длина = 6 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 5; длина 7; длина 6; 'AAAAAA' | 8 |
| Authorization POST /api/internal/authorize: pan | Непустая строка; Длина = 16 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 15; длина 17; длина 16 | 8 |
| Authorization POST /api/internal/authorize: processingCode | Непустая строка; Длина = 6 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 5; длина 7; длина 6; 'AAAAAA' | 8 |
| Authorization POST /api/internal/authorize: currencyCode | Непустая строка; Длина = 3 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 2; длина 4; длина 3; 'AAA' | 8 |
| Authorization POST /api/internal/authorize: terminalId | Непустая строка; Длина = 8 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 7; длина 9; длина 8; 'AAAAAAAA' | 8 |
| Authorization POST /api/internal/authorize: merchantId | Непустая строка; Длина = 15 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 14; длина 16; длина 15 | 8 |
| Authorization POST /api/internal/authorize: mcc | Непустая строка; Длина = 4 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 3; длина 5; длина 4; 'AAAA' | 8 |
| Authorization POST /api/internal/authorize: acquirerId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Authorization POST /api/internal/authorize: issuerId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Authorization POST /api/internal/authorize: amount | Обязательное; ≥ 0 | пропуск/null; нулевое/отрицательное/положительное; нарушение формата | отсутствует; null; -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER' | 8 |
| Authorization POST /api/internal/authorize: transmissionDateTime | Обязательное; формат Instant | пропуск/null; нарушение формата; instant | отсутствует; null; 'NOT_A_DATE'; длина 20 | 4 |
| Authorization POST /api/internal/authorize: terminalType | Перечисление / формат JSON-типа; обязательность по DTO | value-None; value-POS; value-ATM; value-ECOM; value-UNKNOWN | null; 'POS'; 'ATM'; 'ECOM'; 'UNKNOWN' | 5 |
| Logger POST /api/internal/log: mti | Непустая строка; Длина ≤ 4 | пропуск/null; пустое/пробелы; короткое/точное/длинное | отсутствует; null; ''; ' '; длина 1; длина 3; длина 4; длина 5 | 8 |
| Logger POST /api/internal/log: stan | Непустая строка; 6 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 5; длина 7; длина 6; 'AAAAAA' | 8 |
| Logger POST /api/internal/log: pan | Непустая строка; 16 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 15; длина 17; длина 16 | 8 |
| Logger POST /api/internal/log: processingCode | Непустая строка; 6 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 5; длина 7; длина 6; 'AAAAAA' | 8 |
| Logger POST /api/internal/log: currencyCode | Непустая строка; 3 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 2; длина 4; длина 3; 'AAA' | 8 |
| Logger POST /api/internal/log: terminalId | Непустая строка; Длина ≤ 8 | пропуск/null; пустое/пробелы; короткое/точное/длинное | отсутствует; null; ''; ' '; длина 1; длина 7; длина 8; длина 9 | 8 |
| Logger POST /api/internal/log: merchantId | Непустая строка; Длина ≤ 15 | пропуск/null; пустое/пробелы; короткое/точное/длинное | отсутствует; null; ''; ' '; длина 1; длина 14; длина 15; длина 16 | 8 |
| Logger POST /api/internal/log: mcc | Непустая строка; 4 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 3; длина 5; длина 4; 'AAAA' | 8 |
| Logger POST /api/internal/log: acquirerId | Непустая строка; Длина ≤ 10 | пропуск/null; пустое/пробелы; короткое/точное/длинное | отсутствует; null; ''; ' '; длина 1; длина 9; длина 10; длина 11 | 8 |
| Logger POST /api/internal/log: rrn | Длина ≤ 12 | короткое/точное/длинное; пустое/пробелы; пропуск/null | длина 1; длина 11; длина 12; длина 13; ''; null; отсутствует | 7 |
| Logger POST /api/internal/log: terminalType | Длина ≤ 10 | короткое/точное/длинное; пустое/пробелы; пропуск/null | длина 1; длина 9; длина 10; длина 11; ''; null; отсутствует | 7 |
| Logger POST /api/internal/log: issuerId | Длина ≤ 10 | короткое/точное/длинное; пустое/пробелы; пропуск/null | длина 1; длина 9; длина 10; длина 11; ''; null; отсутствует | 7 |
| Logger POST /api/internal/log: declineReason | Длина ≤ 100 | короткое/точное/длинное; пустое/пробелы; пропуск/null | длина 1; длина 99; длина 100; длина 101; ''; null; отсутствует | 7 |
| Logger POST /api/internal/log: authCode | Длина ≤ 6 | короткое/точное/длинное; пустое/пробелы; пропуск/null | длина 1; длина 5; длина 6; длина 7; ''; null; отсутствует | 7 |
| Logger POST /api/internal/log: id | Обязательное; формат UUID | пропуск/null; нарушение формата | отсутствует; null; 'NOT_A_UUID' | 3 |
| Logger POST /api/internal/log: amount | Обязательное; > 0 | пропуск/null; нулевое/отрицательное/положительное; нарушение формата | отсутствует; null; -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER' | 8 |
| Logger POST /api/internal/log: acquiringFee | ≥ 0 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; -0.01; 0.01; null; отсутствует; 'NOT_A_NUMBER' | 8 |
| Logger POST /api/internal/log: processingTimeMs | ≥ 0 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; null; отсутствует; 'NOT_A_NUMBER' | 6 |
| Logger POST /api/internal/log: status | Обязательное; APPROVED, DECLINED | допустимые/недопустимые значения; пропуск/null | 'APPROVED'; 'DECLINED'; 'NOT_AN_ENUM'; отсутствует; null | 5 |
| Logger POST /api/internal/log: transmissionDateTime | Обязательное; формат Instant | пропуск/null; нарушение формата; instant | отсутствует; null; 'NOT_A_DATE'; длина 20 | 4 |
| Logger POST /api/internal/log: createdAt | Обязательное; формат Instant | пропуск/null; нарушение формата; instant | отсутствует; null; 'NOT_A_DATE'; длина 20 | 4 |
| Terminal POST /api/simulator/terminal/run: count | Обязательное; ≥ 1 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; 'NOT_A_NUMBER'; отсутствует; null | 6 |
| Terminal POST /api/simulator/terminal/run: tps | Обязательное; ≥ 1 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; 'NOT_A_NUMBER'; отсутствует; null | 6 |
| Merchant POST /api/simulator/merchant/run: count | ≥ 1 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; 'NOT_A_NUMBER'; отсутствует; null | 6 |
| Merchant POST /api/simulator/merchant/run: tps | ≥ value = 1, message = "tps must be >= 1" | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; null; отсутствует; 'NOT_A_NUMBER' | 6 |
| Terminal POST /api/simulator/terminal/run: scenario | Обязательное; normal, mixed, high_value, night_time, declines_test | допустимые/недопустимые значения; пропуск/null | 'normal'; 'mixed'; 'high_value'; 'night_time'; 'declines_test'; 'NOT_AN_ENUM'; отсутствует; null | 8 |
| Merchant POST /api/simulator/merchant/run: scenario | Обязательное; grocery, electronics, restaurant, travel | допустимые/недопустимые значения; пропуск/null | 'grocery'; 'electronics'; 'restaurant'; 'travel'; 'NOT_AN_ENUM'; отсутствует; null | 7 |
| Terminal POST /api/simulator/terminal/start-continuous: tps | Обязательное; ≥ 1 | нулевое/отрицательное/положительное; нарушение формата; пропуск/null | -1; 0; 1; 'NOT_A_NUMBER'; отсутствует; null | 6 |
| Terminal POST /api/simulator/terminal/start-continuous: transactionType | Обязательное; NORMAL, HIGH_VALUE, ALMOST_DAILY_LIMIT, BLOCKED, NO_MONEY, MORE_THAN_DAILY_LIMIT, INVALID_PAN | допустимые/недопустимые значения; пропуск/null | 'NORMAL'; 'HIGH_VALUE'; длина 18; 'BLOCKED'; 'NO_MONEY'; длина 21; 'INVALID_PAN'; 'NOT_AN_ENUM'; отсутствует; null | 10 |
| Merchant POST /api/simulator/merchant/fee: pan | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Merchant POST /api/simulator/merchant/fee: stan | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Merchant POST /api/simulator/merchant/fee: terminalId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Merchant POST /api/simulator/merchant/fee: transmissionDateTime | Обязательное; формат Instant | пропуск/null; нарушение формата; instant | отсутствует; null; 'NOT_A_DATE'; длина 20 | 4 |
| Gateway POST /api/transactions: mti | Непустое; только 0100 | пропуск/null; пустое/пробелы; invalid-010; invalid-01000; invalid-0200; invalid-ABCD; допустимые/недопустимые значения | отсутствует; null; ''; ' '; '010'; '01000'; '0200'; 'ABCD'; '0100' | 9 |
| Gateway POST /api/transactions: stan | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Gateway POST /api/transactions: pan | Непустое; 16 цифр | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 15; длина 17; длина 16 | 8 |
| Gateway POST /api/transactions: processingCode | Непустое; длина 6 не проверяется (D15) | пропуск/null; пустое/пробелы; допустимые/недопустимые значения | отсутствует; null; ''; ' '; 'A'; '11111'; '111111'; '1111111'; 'UNKNOWN' | 9 |
| Gateway POST /api/transactions: currencyCode | Непустое; длина 3 | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 2; длина 4; длина 3; 'AAA' | 8 |
| Gateway POST /api/transactions: terminalId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Gateway POST /api/transactions: merchantId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Gateway POST /api/transactions: mcc | Непустое; 4 цифры | пропуск/null; пустое/пробелы; короткое/точное/длинное; нарушение формата | отсутствует; null; ''; ' '; длина 3; длина 5; длина 4; 'AAAA' | 8 |
| Gateway POST /api/transactions: acquirerId | Непустая строка | пропуск/null; пустое/пробелы; minimum-nonblank | отсутствует; null; ''; ' '; 'A' | 5 |
| Gateway POST /api/transactions: amount | Обязательное; > 0 | пропуск/null; нулевое/отрицательное/положительное; нарушение формата | отсутствует; null; -1; 0; 1; -0.01; 0.01; 'NOT_A_NUMBER' | 8 |
| Gateway POST /api/transactions: transmissionDateTime | Обязательный Instant; формат Instant | пропуск/null; нарушение формата; instant | отсутствует; null; 'NOT_A_DATE'; длина 20 | 4 |
| Gateway POST /api/transactions: terminalType | Объявлено POS/ATM/ECOM; String без проверки (D15) | допустимые/недопустимые значения | 'A'; '11111'; '111111'; '1111111'; 'UNKNOWN' | 5 |
| CMS GET /api/cards: limit | > 0; ≤ 10000 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; 10000; 10001; отсутствует; 'NOT_A_NUMBER' | 7 |
| CMS GET /api/cards: offset | ≥ 0 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; отсутствует; 'NOT_A_NUMBER' | 5 |
| CMS GET /api/cards: bin | 6 цифр; параметр необязателен | короткое/точное/длинное; нарушение формата; пустое/пробелы | длина 5; длина 6; длина 7; 'AAAAAA'; '' | 5 |
| CMS GET /api/cards: issuerId | 1–10 символов A–Z/0–9 | короткое/точное/длинное; invalid-lowercase; invalid-ABC@12 | длина 0; длина 1; длина 10; длина 11; 'lowercase'; 'ABC@12' | 6 |
| CMS GET /api/cards: status | ACTIVE/INACTIVE/BLOCKED/EXPIRED; DELETED из схемы не разбирается (D16); ACTIVE, INACTIVE, BLOCKED, EXPIRED | допустимые/недопустимые значения; declared-DELETED | 'ACTIVE'; 'INACTIVE'; 'BLOCKED'; 'EXPIRED'; 'NOT_AN_ENUM'; 'DELETED' | 6 |
| CMS GET /api/cards: startDate | Необязательный Instant | valid; нарушение формата | длина 20; 'NOT_A_DATE' | 2 |
| CMS GET /api/cards: endDate | Необязательный Instant | valid; нарушение формата | длина 20; 'NOT_A_DATE' | 2 |
| Logger GET /api/transactions/search: limit | 1..500 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; 500; 501; отсутствует; 'NOT_A_NUMBER' | 7 |
| Logger GET /api/transactions/search: offset | ≥ 0 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; отсутствует; 'NOT_A_NUMBER' | 5 |
| Logger GET /api/transactions/search: status | APPROVED/DECLINED; APPROVED, DECLINED | допустимые/недопустимые значения | 'APPROVED'; 'DECLINED'; 'NOT_AN_ENUM' | 3 |
| Logger GET /api/transactions/search: dateFrom | Необязательная LocalDate | valid; нарушение формата | '2026-12-01'; 'NOT_A_DATE' | 2 |
| Logger GET /api/transactions/search: dateTo | Необязательная LocalDate | valid; нарушение формата | '2026-12-01'; 'NOT_A_DATE' | 2 |
| Logger GET /api/transactions/search: $range | dateFrom ≤ dateTo; одна граница может отсутствовать | equal; ascending; inverted | сочетание полей | 3 |
| Logger GET /api/transactions/export: limit | 1..500 при валидации DTO; экспорт игнорирует размер страницы | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; 500; 501; отсутствует; 'NOT_A_NUMBER' | 7 |
| Logger GET /api/transactions/export: offset | ≥ 0 при валидации DTO | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; отсутствует; 'NOT_A_NUMBER' | 5 |
| Logger GET /api/transactions/export: status | APPROVED/DECLINED; APPROVED, DECLINED | допустимые/недопустимые значения | 'APPROVED'; 'DECLINED'; 'NOT_AN_ENUM' | 3 |
| Logger GET /api/transactions/export: dateFrom | Необязательная LocalDate | valid; нарушение формата | '2026-12-01'; 'NOT_A_DATE' | 2 |
| Logger GET /api/transactions/export: dateTo | Необязательная LocalDate | valid; нарушение формата | '2026-12-01'; 'NOT_A_DATE' | 2 |
| Logger GET /api/transactions/export: $range | dateFrom ≤ dateTo; одна граница может отсутствовать | equal; ascending; inverted | сочетание полей | 3 |
| Logger GET /api/dashboard/recent: limit | 1..500 | нулевое/отрицательное/положительное; пропуск/null; нарушение формата | -1; 0; 1; 500; 501; отсутствует; 'NOT_A_NUMBER' | 7 |
| Logger GET /api/dashboard/charts: from | Необязательный Instant | valid; нарушение формата | длина 20; 'NOT_A_DATE' | 2 |
| Logger GET /api/dashboard/charts: to | Необязательный Instant | valid; нарушение формата | длина 20; 'NOT_A_DATE' | 2 |
| Logger GET /api/dashboard/charts: $range | from ≤ to; одна граница может отсутствовать | equal; ascending; inverted | сочетание полей | 3 |
| Logger GET /api/dashboard/charts: granularity | hour/day; по умолчанию hour | hour; day; invalid-week; invalid- | 'hour'; 'day'; 'week'; '' | 4 |
| CMS POST /api/cards: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS PATCH /api/cards/{pan}: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS POST /api/cards/{pan}/reserve: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS POST /api/cards/{pan}/rollback: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS POST /api/cards/bulk-update: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS POST /api/cards/generate: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS POST /api/bins: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Authorization POST /api/internal/authorize: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Authorization POST /api/internal/rollback: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Logger POST /api/internal/log: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Terminal POST /api/simulator/terminal/run: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Terminal POST /api/simulator/terminal/start-continuous: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Merchant POST /api/simulator/merchant/run: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Merchant POST /api/simulator/merchant/fee: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| Gateway POST /api/transactions: тело | Обязательное тело: корректный JSON-объект | пустое/пробелы; пропуск/null; array; malformed | ''; 'null'; '[]'; '{' | 4 |
| CMS generation: count | count ≤ 10000 | допустимые и недопустимые классы | 9999; 10000; 10001 | 3 |
| CMS PATCH: dailyLimit/monthlyLimit | dailyLimit ≤ monthlyLimit | допустимые и недопустимые классы | 9999 < 10000; 10000 = 10000; 10001 > 10000 | 3 |
| CMS reserve: amount | @Positive допускает null; необходимое значение не проверяется (D17) | допустимые и недопустимые классы | missing; null | 2 |
| CMS bins: issuerId | @IssuerId не активен; проверка через настоящий сервис и чтение/удаление через API (D18) | допустимые и недопустимые классы | 0; 1; 5; 6; 10; 11; lowercase; punctuation; null; missing | 10 |
| CMS bins: bin | @Bin допускает null; необходимое значение не проверяется до сохранения (D17) | допустимые и недопустимые классы | missing; null | 2 |
| Switch: общий AuthorizationRequest | Ограничения DTO не активированы без @Valid (D19) | null, пустые строки, нарушение длины, отрицательная сумма | n−1/n+1; −1; отсутствие обязательного значения | 39 |

В [матрице валидации](validation-inventory.json) учтены 761 проверка входных данных, 20 проверок правил сервисов и 39 проверок общего DTO в Switch. Проблемы с диагностикой и неактивными ограничениями описаны в D03, D04 и D15–D19.

## 4. Расхождения контракта и реализации

| Декларировано | Наблюдается | Источник декларации | Классификация |
|---|---|---|---|
| mti ответа = 0110 | При APPROVED возвращается 0100 | `docs/api-spec.md`, §3, AuthorizationResponse | Дефект ответа (D01). По спецификации 0110 отличает ответ от запроса. |
| expiryDate в формате MMYY | Возвращается YYYY-MM | `docs/api-spec.md`, модель Card; описание CardModel | Дефект формата (D02). Клиент, ожидающий MMYY по спецификации, не разберёт дату. |
| Ошибка определяет поле и нарушенное правило | CMS не указывает поле; Authorization возвращает стандартный Bad Request | Требования практики; обработчики ошибок сервисов | Дефект диагностики (D03). Клиенту нужны поле и правило, чтобы исправить запрос. |
| Ошибка диапазона объясняет нарушение from ≤ to | HTTP 400, но message пустое | `@ValidDateRange`; GlobalExceptionHandler Logger | Дефект диагностики (D04). Клиент не узнаёт о нарушении правила DTO. |
| Идентичная повторная доставка возвращает 200 | При наносекундах первый запрос возвращает 201, повтор — 409 | InternalTransactionController; TransactionMapper.matches | Дефект идемпотентности (D05). По контракту Logger повтор безопасен. Потеря точности даёт ложный конфликт. |
| Контроллер предоставляет GET /api/simulator/merchants | Напрямую Merchant отвечает 200, Gateway — 404 | SimulationController; маршруты Gateway | Дефект маршрутизации (D06). Операция из схемы Merchant недоступна внешнему клиенту. |
| Для terminal/run достаточно count и scenario | Реализация требует также tps ≥ 1 | `docs/api-spec.md`, §4; TerminalRunRequest | Неполнота спецификации (D07). Для запуска нужен tps по правилам DTO, иначе запрос отклоняется. |
| Спецификация перечисляет доступные операции | В контроллерах есть дополнительные операции карт, export, charts, continuous, fee и rollback | `docs/api-spec.md`; контроллеры; маршруты Gateway | Неполнота спецификации (D08). Клиент не видит всех доступных операций. Основание для тестов — код и маршруты. |
| Для внутреннего authorize описан 200 | Реализованы также 400, 403, 404, 406, 415, 422, 500 и 503 | `docs/api-spec.md`, §7; AuthControllerImpl | Неполнота спецификации (D09). Клиенту нужны обработчики ошибок из контракта контроллера. |
| Создание карты может вернуть 409 при совпадении PAN | PAN генерируется сервисом; коллизии повторяются, исчерпание попыток отображается в 400 | `docs/api-spec.md`, §2; CardServiceImpl и обработчик ошибок | Неточность спецификации (D10). Клиент не задаёт PAN и не может вызвать 409. Тесты следуют алгоритму CMS. |
| Прокси OpenAPI CMS публикует /api/bins и /api/bins/{bin} с сервером Gateway | Контроллеры CMS есть, но Gateway маршрутизирует только /api/cards/**; /api/bins через Gateway возвращает 404 | `/cards-docs`; BinIssuerController; Gateway application.yml | Дефект публикации схемы (D11). Клиент, сгенерированный по схеме, обратится к отсутствующему маршруту. |
| Недоступная зависимость отображается Gateway в 503 | При отказе соединения пять прокси OpenAPI возвращают 500 из-за отсутствия `metadata.serviceName`. При завершении работы сам Gateway возвращает 503 с `Retry-After` | `DownstreamErrorFilter`, `GracefulShutdownFilter`, маршруты OpenAPI в `application.yml` | Дефект Gateway (D12). При отказе зависимости клиент не получает предусмотренный сигнал временной недоступности. |
| Ответ зависит от Accept | После JSON-запроса GET карт кэш возвращает 200 JSON и при Accept: application/xml; без кэша — 406 | HTTP-согласование представления; ResponseCachingGatewayFilterFactory | Дефект ключа кэша (D13). Клиент может получить представление, исключённое заголовком Accept. |
| Недоступность БД относится к техническому отказу | DB_UNAVAILABLE возвращает HTTP 400, responseCode=96, declineReason=DB_UNAVAILABLE | DeclineOutcome.DB_UNAVAILABLE; AuthControllerImpl | Дефект классификации (D14). Технический отказ представлен как ошибка запроса. Для выбора повтора важна причина отказа. |
| terminalType — POS/ATM/ECOM; processingCode имеет длину 6 | Gateway пропускает другую длину processingCode; terminalType принимается произвольной строкой в Gateway и DTO Authorization | docs/api-spec.md, модель AuthorizationRequest; TransactionRequestValidator | Дефект валидации (D15). Проходят значения вне контракта спецификации. |
| Неверный JSON или тип входного параметра — клиентская ошибка | CMS возвращает 500 для неверного JSON/enum/числа; Logger recent — 500 для неверного типа limit. В фильтре карт DELETED из схемы не входит в enum | Раздел ошибок спецификации; обработчики исключений CMS/Logger | Дефект классификации (D16). Клиент получает серверную ошибку вместо указания на неверный ввод. |
| Для reserve нужна сумма, для BIN-записи нужен BIN/issuerId | null/пропуск проходят DTO-валидацию и заканчиваются 500 в настоящем сервисе | ReserveRequest; CreateBinIssuerRequest; требования операции | Дефект обязательности (D17). Для выполнения операции нужно отклонять неполный запрос до вызова сервиса. |
| @IssuerId требует 6–10 заглавных букв и цифр | Аннотация не имеет @Constraint/Retention(RUNTIME); короткие, строчные, пустые значения сохраняются, длинные дают 500 | IssuerId.java; IssuerIdValidator; POST /api/bins | Неактивная аннотация (D18). В хранилище попадают значения вне правил валидатора. |
| Общий AuthorizationRequest задаёт обязательность и длины | В RouteController нет @Valid: 39 нарушений DTO доходят до сервиса; при контролируемом успешном результате сервиса HTTP 200 | AuthorizationRequest; RouteController.routeTransaction | Дефект контроллера (D19). Внутренний клиент может передать сервису данные, нарушающие ограничения DTO. |
| При недоступности Switch Gateway возвращает 503 | При остановке Switch имя сервиса не разрешается. POST /api/transactions даёт 500, GET /health — 503. При отказе TCP-соединения транзакция получает 503 | `docs/api-spec.md`, §3, `DownstreamExceptionUtils` | Дефект Gateway (D20). По спецификации нужен 503, иначе клиент не распознаёт временный отказ |
| При ошибке доступа к БД Logger возвращает 503 и retryAfterMs = 1000 | При остановке PostgreSQL все семь операций Logger возвращают 500 и retryAfterMs = 0. Открытие транзакции завершается CannotCreateTransactionException. Для DataAccessException подтверждён 503 | `GlobalExceptionHandler.handleDatabaseAccess` и `handleInternalError` в Logger | Пробел в обработке исключений (D21). Для временной недоступности БД ожидается 503 с интервалом повтора. При 500 клиент теряет эту подсказку |

## 5. Обоснование достаточности

[Сопоставление спецификации, контроллеров и маршрутов Gateway](endpoint-inventory.json) даёт 53 операции. Все они проверены, включая OpenAPI, Actuator и BIN lookup. Публичный `POST /api/transactions` и внутренний `POST /api/internal/route` показаны раздельно. Для 53 операций проверены все 235 сочетаний операции и достижимого HTTP-статуса, для публичного маршрута — ещё семь. В [матрице статусов](status-coverage.json) каждая проверка учитывается один раз на операцию. Один тест может проверять несколько операций. Заявленный для создания карты 409 недостижим через входные данные (D10).

Для 22 моделей проверены 67 полей с аннотациями и 126 групп правил. Выделены допустимые значения, пропуск, null, пустая строка, неверный формат и тип. Для длин, сумм и лимитов проверены сами границы и соседние значения. [13 бизнес-отказов и 30 путей](business-decline-paths.json) различаются по паре `responseCode` и `declineReason`. Например, срок карты истёк по её статусу либо дата операции вышла за срок активной карты. Повторная доставка проверена для новой записи, точного повтора и конфликта данных при совпадении ключа.

Каждый сценарий фильтрации создаёт свои данные через API. Ожидаемые результаты вычисляются по выборке без фильтров. [Матрицы запросов](query-coverage.json) подтверждают 542 из 542 пар значений. Поиск и экспорт проверяют по девять сочетаний `merchantId` и `issuerId`. Проверены пустые результаты, границы и обратный порядок дат, размер и смещение страницы, значения по умолчанию. Экспорт учитывает фильтры и игнорирует пагинацию.

После отправки через Gateway тест ждёт появления транзакции в поиске до 10 секунд. При отказе RabbitMQ он проверяет восстановление баланса и отсутствие записи в течение трёх секунд до и после восстановления брокера. Awaitility опрашивает API каждые 200 мс. [Аварийные сценарии](evidence/outages/) используют изолированный стек. Редкие ошибки зависимостей воспроизводятся в отдельных JVM. Для пяти маршрутов OpenAPI тест включает признак завершения работы в изолированном Gateway. Штатный фильтр формирует ответ `503` и заголовок `Retry-After: 2`.

За пределами задания остаются WebSocket, прямые проверки PostgreSQL и RabbitMQ и внутренний `/api/notifications`, который не участвует в цепочке авторизации и логирования и недоступен через Gateway. Симуляторы выбирают карты из общего пула, поэтому тесты проверяют счётчики и структуру ответа без привязки к конкретному исходу.

[Три последовательных прогона](evidence/verification.json) прошли без падений, ошибок и пропусков. В каждом прошли 524 основных теста, 1 024 проверки HTTP-статусов и валидации, 5 проверок отказов и ограничения запросов. Итого 1 553 теста за прогон.

## 6. Доказательства работоспособности проверок

| Тест | Внесённое изменение | Результат |
|---|---|---|
| `GatewayTest.healthContract` | Ожидаемое значение service заменено на broken-gateway | [Тест упал](evidence/health-service-red-TEST-com.processing.api.GatewayTest.xml), сервис вернул `gateway`. [После восстановления прошёл](evidence/health-service-green-TEST-com.processing.api.GatewayTest.xml) |
| `CardsTest.createReadPatchAndCache` | Ожидаемый баланс 1000000 заменён на 999999 | [Тест упал](evidence/card-balance-red-TEST-com.processing.api.CardsTest.xml), баланс равен 1000000. [После восстановления прошёл](evidence/card-balance-green-TEST-com.processing.api.CardsTest.xml) |
| `LoggerTest.idempotentDelivery` | В отдельной копии Logger отключена дедупликация | [Тест упал](evidence/dedup-disabled-red-TEST-com.processing.api.LoggerTest.xml), повтор вернул 201 вместо 200. [После восстановления прошёл](evidence/dedup-restored-green-TEST-com.processing.api.LoggerTest.xml) |

## 7. Порядок запуска

Нужны JDK 21, Maven, Python 3.9 или новее, PowerShell 7 и работающий Docker с Compose V2. Запустите тесты из корня репозитория.

```powershell
pwsh -File scripts/run-api-tests.ps1
```

Команда поднимает изолированный стек `smp-lab5`, трижды выполняет весь набор, сохраняет результаты в `services/api-tests/target/evidence/full/` и удаляет тестовый стек. [GitHub Actions](../../.github/workflows/api-tests.yml) запускает проверки при push в `lab5` или `practice-5-*` и при pull request. Перед удалением стека CI дополнительно запускает [три проверки с намеренными изменениями](evidence/mutations.json). Локально проверены конфигурация (`actionlint`) и выбор шагов для обоих событий (`act --dryrun`).
