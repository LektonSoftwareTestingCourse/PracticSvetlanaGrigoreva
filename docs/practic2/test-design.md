# Test design ядра СМП

## Основание и соглашения

Объекты: Authorization и Card Management. Основание — `tz/04-authorization.md`, `tz/05-card-management.md` и `docs/api/openapi.yaml`. Суммы указаны в копейках. Базовая карта: существующая, `ACTIVE`, срок действия позже текущего месяца, дневной лимит 15 000 000, месячный 300 000 000, доступный баланс 100 000 000; использованные лимиты равны нулю. Один негативный класс проверяется одним изолированным тестом. В pairwise-наборе сочетание признаков проверяет взаимодействие и не заменяет изолированные негативные кейсы.

Связанные требования:

- **AUTH-1** — карта должна существовать;
- **AUTH-2** — проверка статуса и срока действия;
- **AUTH-3** — дневной и месячный лимиты;
- **AUTH-4** — доступный баланс;
- **AUTH-5** — резервирование, RRN/authCode, ответ `00`;
- **AUTH-6** — недоступность Card Management даёт `05/ISSUER_TIMEOUT`;
- **CM-1** — создание карты, PAN по Луну, MMYY, `ACTIVE`;
- **CM-2** — получение/список/фильтры;
- **CM-3** — частичное обновление;
- **CM-4** — мягкое удаление;
- **CM-5** — генерация карт;
- **CM-6** — резервирование средств.

## Классы эквивалентности

### Authorization

| Параметр | Валидные классы и представители | Невалидные/отказные классы и представители | Ожидаемый результат |
|---|---|---|---|
| PAN | существующий `4000001234560001` | неизвестный валидного формата; неверная длина/символы | APPROVED при прочих условиях; неизвестный → `14`, нарушенная схема → 4xx на границе API |
| Статус | `ACTIVE` | `INACTIVE`, `BLOCKED`, `EXPIRED` | inactive/blocked → DECLINED с соответствующей причиной; expired → `54` |
| expiryDate | будущий месяц; текущий месяц | прошедший месяц; неверный MMYY | будущий/текущий действительны, прошедший → `54`; неверный формат должен быть отвергнут Card Management |
| Сумма | положительная в пределах всех ресурсов | `0`, отрицательная, выше лимита/баланса | схема требует `amount >= 1`; превышение → `61` или `51` по порядку проверок |
| Дневной лимит | `usage + amount <= dailyLimit` | `usage + amount > dailyLimit` | `00` либо `61` |
| Месячный лимит | `monthUsage + amount <= monthlyLimit` | `monthUsage + amount > monthlyLimit` | `00` либо `61` |
| Баланс | `amount <= availableBalance` | `amount > availableBalance` | `00` либо `51` |
| Доступность CMS | доступен | timeout/5xx/недоступен | обычная обработка либо `05/ISSUER_TIMEOUT` |

### Card Management

| Параметр/операция | Валидные классы и представители | Невалидные классы и представители | Ожидаемый результат |
|---|---|---|---|
| BIN при создании | 6 цифр: `400000` | 5/7 цифр, буквы, пусто | карта создана либо 4xx |
| cardholderName | непустая латиница до 255 символов | пусто, >255 | карта создана либо 4xx |
| PAN в path | 16 цифр, Лун валиден, существует | Лун невалиден; неверная длина; не существует | 2xx, 4xx либо 404 соответственно |
| expiryDate | сгенерированный корректный MMYY | месяц `00/13`; неверная длина | корректный ответ; некорректное значение не должно сохраняться |
| status | ACTIVE/INACTIVE/BLOCKED; чтение EXPIRED | недопустимый enum; DELETED в публичной выдаче | update 2xx; неверный enum 4xx; DELETED скрыт |
| limit/баланс | положительное целое | ноль; отрицательное | ТЗ не задаёт минимум: ожидаемое поведение требует согласования; тест фиксирует фактический результат |
| list limit | `1`, `50`, `10000` при поддержке | `0`, отрицательное, не число | список либо 4xx |
| generate count | `1..10000` | `0`, `10001`, отрицательное | 2xx либо 4xx |
| reserve amount | `1..availableBalance` | `0`, отрицательное, выше баланса | баланс уменьшается либо 4xx/конфликт; превышение требует согласования контракта |

### Изолированные тест-кейсы классов

Общие шаги Authorization: подготовить карту/счётчики по предусловию; отправить `POST /api/internal/authorize`; проверить тело ответа, баланс и `limit_usage`. Общие шаги Card Management: отправить указанный запрос; проверить HTTP-код, тело и состояние БД через публичный API.

| ID | Требование | Вид/источник | Предусловие и данные | Ожидаемый результат |
|---|---|---|---|---|
| EC-A01 | AUTH-1..5 | позитивный, валидные классы | базовая карта, amount=1000 | APPROVED, `00`; баланс −1000; лимиты +1000; RRN/authCode валидны |
| EC-A02 | AUTH-1 | негативный, неизвестный PAN | один неизвестный 16-значный PAN | DECLINED, `14`; состояние не меняется |
| EC-A03 | AUTH-2 | негативный, INACTIVE | изменить только status=INACTIVE | DECLINED, причина `CARD_INACTIVE`; списания нет |
| EC-A04 | AUTH-2 | негативный, BLOCKED | изменить только status=BLOCKED | DECLINED, причина `CARD_BLOCKED`; списания нет |
| EC-A05 | AUTH-2 | негативный, EXPIRED | изменить только status=EXPIRED | DECLINED, `54`; списания нет |
| EC-A06 | AUTH-2 | негативный, срок истёк | ACTIVE, expiryDate=предыдущий месяц | DECLINED, `54`; списания нет |
| EC-A07 | AUTH-3 | негативный, daily exceeded | только дневной остаток меньше amount | DECLINED, `61`; списания нет |
| EC-A08 | AUTH-3 | негативный, monthly exceeded | daily достаточно, месячный остаток меньше amount | DECLINED, `61`; списания нет |
| EC-A09 | AUTH-4 | негативный, insufficient funds | оба лимита достаточны, баланс меньше amount | DECLINED, `51`; списания нет |
| EC-A10 | AUTH-6 | негативный, CMS unavailable | остановить только Card Management | DECLINED, `05`, `ISSUER_TIMEOUT`; нет частичного изменения |
| EC-C01 | CM-1 | позитивный, create | валидные BIN/name/limits/balance | создана ACTIVE-карта, PAN=16 цифр и проходит Луна, expiry=текущий месяц+3 года |
| EC-C02 | CM-1 | негативный, BIN format | только BIN=`40000` | 4xx, карта не создана |
| EC-C03 | CM-1 | негативный, missing name | только `cardholderName` отсутствует | 4xx, карта не создана |
| EC-C04 | CM-2 | позитивный, existing PAN | GET существующей карты | 200 и данные той же карты |
| EC-C05 | CM-2 | негативный, missing PAN | GET неизвестного валидного PAN | 404 |
| EC-C06 | CM-3 | позитивный, partial patch | PATCH только status=BLOCKED | 200; изменён только статус |
| EC-C07 | CM-3 | негативный enum | PATCH только status=`UNKNOWN` | 4xx; запись не изменена |
| EC-C08 | CM-4 | позитивный, soft delete | DELETE существующей карты | успешный ответ; последующие GET/list не возвращают карту |
| EC-C09 | CM-5 | позитивный, generation | count=100, 5 валидных BIN | generated=100; BIN распределены равномерно; PAN/expiry валидны |
| EC-C10 | CM-5 | негативный, count | только count=10001 | 4xx, карты не созданы |
| EC-C11 | CM-6 | позитивный, reserve | balance=10000, amount=1000, уникальный RRN | 200; balance=9000 |
| EC-C12 | CM-6 | негативный, zero amount | только amount=0 | 4xx согласно OpenAPI `minimum: 1`; баланс не меняется |

## Граничные значения

### Набор BVA

| ID | Требование | Граница | OFF− / ON / OFF+ | Ожидаемый результат |
|---|---|---|---|---|
| BVA-A01 | AUTH-3 | остаток dailyLimit=10 000 | 9 999 / 10 000 / 10 001 | `00` / `00` / `61` |
| BVA-A02 | AUTH-3 | остаток monthlyLimit=10 000 | 9 999 / 10 000 / 10 001 | `00` / `00` / `61` |
| BVA-A03 | AUTH-4 | availableBalance=10 000 | 9 999 / 10 000 / 10 001 | `00` / `00` / `51` |
| BVA-A04 | AUTH request | minimum amount=1 | 0 / 1 / 2 | 4xx / обработка / обработка |
| BVA-A05 | AUTH-2 | граница месяца expiry | предыдущий / текущий / следующий месяц | `54` / действует / действует |
| BVA-C01 | CM-1 | BIN length=6 | 5 / 6 / 7 цифр | 4xx / создана / 4xx |
| BVA-C02 | CM PAN | PAN length=16 | 15 / 16 / 17 цифр | 4xx / обработка / 4xx |
| BVA-C03 | CM PAN | контрольная сумма Луна | изменить контрольную / корректная / изменить соседнюю цифру | 4xx / обработка / 4xx |
| BVA-C04 | CM-1 | name maxLength=255 | 254 / 255 / 256 символов | создана / создана / 4xx |
| BVA-C05 | CM-5 | count minimum=1 | 0 / 1 / 2 | 4xx / 1 карта / 2 карты |
| BVA-C06 | CM-5 | count maximum=10000 | 9999 / 10000 / 10001 | создано 9999 / 10000 / 4xx |
| BVA-C07 | CM-6 | reserve minimum=1 | 0 / 1 / 2 | 4xx / −1 / −2 от баланса |
| BVA-C08 | CM expiry | месяц MMYY | `00YY` / `01YY` / `02YY`; `12YY` / `13YY` | неверно / верно / верно; верно / неверно |

Для BVA-A01..A03 каждый вариант выполняется на новой карте или после полного сброса использованных значений. При одновременной близости нескольких границ остальные ресурсы выставляются заведомо достаточными, чтобы проверить ровно одну границу.

## Попарное тестирование (pairwise)

### Модели и метод

- Authorization: [`pict/model.txt`](pict/model.txt), результат — [`pict/cases.txt`](pict/cases.txt), 7 параметров, 26 строк.
- Card Management: [`pict/model-card-management.txt`](pict/model-card-management.txt), результат — [`pict/cases-card-management.txt`](pict/cases-card-management.txt), 7 параметров, 24 строки.

Ограничения исключают заведомо недостижимые сочетания: после отклоняющего статуса Authorization не проверяет денежные условия; при просроченном сроке не проверяется баланс; create генерирует PAN/expiry и ACTIVE-статус; GET/DELETE не используют денежные поля тела. Все допустимые пары параметров покрыты хотя бы одной строкой. Критичные сочетания `ACTIVE + exact limit + exact balance`, конкурентное резервирование и отказ CMS добавлены вручную, потому что pairwise не гарантирует покрытие троек и временных взаимодействий.

### Оракулы pairwise

**Authorization:** порядок решения соответствует ТЗ: не-ACTIVE → отказ по статусу (`EXPIRED` → `54`); затем expired expiry → `54`; `amount_vs_daily=above` → `61`; затем monthly=above → `61`; затем balance=above → `51`; иначе APPROVED/`00`. Для APPROVED баланс и оба счётчика увеличиваются/уменьшаются ровно на amount, для DECLINED состояние неизменно.

**Card Management:** `create` генерирует valid PAN/MMYY и ACTIVE независимо от серверных полей; для GET/UPDATE/DELETE неизвестный PAN → 404, неверный формат/Luhn → 4xx (если точный код не определён ТЗ). UPDATE с неподдерживаемым `EXPIRED`, отрицательными денежными значениями или нарушением согласованного инварианта отклоняется без изменения записи; ноль и отношение monthly к daily помечаются как *contract clarification*, если реализация принимает их, поскольку минимум/соотношение не заданы ТЗ. Параметры, неприменимые к выбранной операции, задают состояние фикстуры и проверяются на отсутствие побочного изменения.

### Тест-кейсы Authorization по строкам набора

Общие предусловие/шаг: создать карту и usage согласно вектору, выбрать amount так, чтобы отношения `below/equal/above` выполнялись; отправить authorize; применить оракул выше. Источник каждого кейса — соответствующая строка `cases.txt`.

| ID | Вектор: status / daily / monthly / balance / expiry / terminal / MCC | Ожидаемый результат |
|---|---|---|
| PW-A01 | ACTIVE / below / below / below / valid / POS / grocery | APPROVED `00` |
| PW-A02 | ACTIVE / equal / equal / equal / current / ATM / restaurant | APPROVED `00` |
| PW-A03 | ACTIVE / above / above / below / expired / ECOM / electronics | DECLINED `54` |
| PW-A04 | INACTIVE / below / below / below / current / ATM / travel | DECLINED `CARD_INACTIVE` |
| PW-A05 | ACTIVE / equal / equal / above / valid / ECOM / travel | DECLINED `51` |
| PW-A06 | BLOCKED / below / below / below / expired / ECOM / restaurant | DECLINED `CARD_BLOCKED` |
| PW-A07 | ACTIVE / above / above / above / current / POS / grocery | DECLINED `61` (daily first) |
| PW-A08 | ACTIVE / below / above / equal / valid / ATM / electronics | DECLINED `61` (monthly) |
| PW-A09 | ACTIVE / equal / equal / below / expired / POS / grocery | DECLINED `54` |
| PW-A10 | EXPIRED / below / below / below / current / POS / electronics | DECLINED `54` |
| PW-A11 | ACTIVE / above / below / equal / valid / POS / restaurant | DECLINED `61` |
| PW-A12 | ACTIVE / below / equal / equal / current / ECOM / grocery | APPROVED `00` |
| PW-A13 | ACTIVE / equal / below / above / valid / ATM / electronics | DECLINED `51` |
| PW-A14 | ACTIVE / above / equal / below / expired / ATM / travel | DECLINED `54` |
| PW-A15 | ACTIVE / equal / above / equal / valid / POS / travel | DECLINED `61` |
| PW-A16 | BLOCKED / below / below / below / valid / ATM / grocery | DECLINED `CARD_BLOCKED` |
| PW-A17 | ACTIVE / below / above / above / valid / POS / restaurant | DECLINED `61` (monthly first) |
| PW-A18 | INACTIVE / below / below / below / valid / POS / grocery | DECLINED `CARD_INACTIVE` |
| PW-A19 | INACTIVE / below / below / below / expired / ECOM / restaurant | DECLINED `CARD_INACTIVE` |
| PW-A20 | BLOCKED / below / below / below / current / POS / electronics | DECLINED `CARD_BLOCKED` |
| PW-A21 | EXPIRED / below / below / below / valid / ATM / grocery | DECLINED `54` |
| PW-A22 | EXPIRED / below / below / below / expired / ECOM / restaurant | DECLINED `54` |
| PW-A23 | ACTIVE / below / equal / below / valid / POS / electronics | APPROVED `00` |
| PW-A24 | INACTIVE / below / below / below / valid / POS / electronics | DECLINED `CARD_INACTIVE` |
| PW-A25 | BLOCKED / below / below / below / valid / POS / travel | DECLINED `CARD_BLOCKED` |
| PW-A26 | EXPIRED / below / below / below / valid / POS / travel | DECLINED `54` |

### Тест-кейсы Card Management по строкам набора

Общие предусловие/шаг: создать фикстуру с указанными характеристиками, выполнить operation и проверить ответ/БД по оракулу. Для `create` значения PAN/expiry/status — проверяемые серверные результаты; для остальных операций — состояние/идентификатор фикстуры. Источник — строка `cases-card-management.txt`.

| ID | Вектор: operation / PAN / expiry / status / daily / monthly / balance | Ожидаемый результат |
|---|---|---|
| PW-C01 | create / valid / valid / ACTIVE / positive / greater / positive | 201, корректная ACTIVE-карта |
| PW-C02 | update / valid / bad-month / INACTIVE / zero / equal / zero | результат по контракту; атомарное изменение либо 4xx без изменений |
| PW-C03 | update / bad-Luhn / valid / BLOCKED / negative / less / negative | 4xx, без изменений |
| PW-C04 | update / bad-length / bad-length / EXPIRED / positive / greater / zero | 4xx, без изменений |
| PW-C05 | get / not-found / bad-month / BLOCKED / positive / greater / positive | 404 |
| PW-C06 | update / not-found / bad-length / ACTIVE / zero / equal / negative | 404, без изменений |
| PW-C07 | delete / bad-Luhn / bad-length / INACTIVE / positive / greater / positive | 4xx, без удаления |
| PW-C08 | update / bad-length / valid / EXPIRED / zero / equal / positive | 4xx, без изменений |
| PW-C09 | update / bad-length / bad-month / ACTIVE / negative / less / zero | 4xx, без изменений |
| PW-C10 | update / valid / bad-length / EXPIRED / negative / less / positive | 4xx, без изменений |
| PW-C11 | update / not-found / valid / INACTIVE / negative / less / zero | 404, без изменений |
| PW-C12 | update / bad-Luhn / bad-month / EXPIRED / positive / equal / negative | 4xx, без изменений |
| PW-C13 | update / valid / bad-length / BLOCKED / zero / greater / negative | 4xx из-за отрицательного balance; без изменений |
| PW-C14 | create / valid / valid / ACTIVE / zero / less / zero | contract clarification; при успехе PAN/MMYY/ACTIVE корректны |
| PW-C15 | create / valid / valid / ACTIVE / negative / equal / negative | ожидаемо 4xx; при приёме — дефект/уточнение требований |
| PW-C16 | get / bad-Luhn / valid / ACTIVE / positive / greater / positive | 4xx |
| PW-C17 | get / bad-length / bad-length / INACTIVE / positive / greater / positive | 4xx |
| PW-C18 | update / bad-Luhn / valid / BLOCKED / zero / equal / zero | 4xx, без изменений |
| PW-C19 | delete / bad-length / valid / BLOCKED / positive / greater / positive | 4xx, без удаления |
| PW-C20 | delete / not-found / bad-month / EXPIRED / positive / greater / positive | 404 |
| PW-C21 | update / bad-length / valid / INACTIVE / positive / less / negative | 4xx, без изменений |
| PW-C22 | get / valid / valid / EXPIRED / positive / greater / positive | 200, данные без изменения |
| PW-C23 | delete / valid / valid / ACTIVE / positive / greater / positive | успешное мягкое удаление; GET/list скрывают карту |
| PW-C24 | create / valid / valid / ACTIVE / negative / greater / positive | ожидаемо 4xx; при приёме — дефект/уточнение требований |

## Критичные дополнительные тест-кейсы

| ID | Требование | Предусловие и шаги | Ожидаемый результат |
|---|---|---|---|
| CRIT-01 | AUTH-3..5 | Баланс=daily remainder=monthly remainder=1000; отправить amount=1000 | APPROVED; все три значения достигают границы без превышения |
| CRIT-02 | AUTH-4/CM-6 | Баланс=1000; одновременно отправить две операции по 700 | не более одной APPROVED; баланс неотрицателен, списано не более 1000 |
| CRIT-03 | AUTH-5 | выполнить не менее 20 параллельных успешных операций | все RRN уникальны и состоят из 12 цифр; authCode имеет 6 символов A-Z0-9 |
| CRIT-04 | AUTH-5 | получить APPROVED, затем повторно запросить карту | баланс уменьшен ровно один раз на amount; лимиты увеличены ровно на amount |
| CRIT-05 | AUTH-6 | разорвать связь с CMS во время запроса | управляемый DECLINED `05/ISSUER_TIMEOUT`, нет частичной записи/резерва |
