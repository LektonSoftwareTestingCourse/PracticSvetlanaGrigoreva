# Итоговая тестовая стратегия СМП

18 декабря 2026 г. · Светлана Григорьева

## 1. Цель и границы

В [стратегии практики 2][plan] первый приоритет получила сохранность денег. В сквозных сценариях сверяем ответ Gateway с состоянием карты и резерва, при превышении лимита проверяем счётчики. Затем ищем операцию в журнале. Именно такая проверка выявила три дефекта при внешне корректных отказах `51` и `61`.

В декабре проверены успешная покупка, два отказа, повтор возврата и работа без Bin Lookup. [API-тесты][api] охватили больше вариантов отказов, чем [сквозной набор][e2e]. Проверки Dashboard ограничились HTTP-контрактами. Нагрузочный smoke относится к обычным покупкам на локальном стенде.

## 2. Карта покрытия

Пустая ячейка означает отсутствие подтверждённой проверки на этом уровне. API-тесты взяты из [практики 5](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335733), интеграционные — из [практики 6](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab6/docs/practice-6/integration-test-report.md).

| Требование / сервис | Unit | API | Интеграционные | E2E | Нагрузка |
|---|---|---|---|---|---|
| Gateway · приём покупки | [PAN и сумма][validator] | [Запрос и ответ][gateway] | | [SC-001][sc1] | [TPS и p95][load] |
| Gateway · ограничение частоты | | [429 и восстановление][rate] | | | |
| Switch · маршрутизация и компенсация | [RouteService][route] | [Маршрут][routing] | [Покупка до Logger][flow] | [SC-001][sc1] | [Путь покупки][load] |
| BIN · выбор эмитента | [BinIssuer][issuer] | [BIN][bins] | | [SC-005][sc5] | |
| Authorization · баланс и лимиты | [Решение][authUnit] | [Границы сумм][authApi] | [Счётчики PostgreSQL][limits] | [SC-002][sc2], [SC-003][sc3] | [Код 00][load] |
| Card Management · карта и резерв | [Card][card] | [Резерв][reserve] | [Сохранение карты][repository] | [SC-001][sc1], [SC-002][sc2] | [Пул карт][load] |
| Card Management · однократный возврат | | [Повтор по RRN][reserve] | | [SC-004][sc4] | |
| Transaction Logger · доставка и дубли | [Клиент][loggerUnit] | [Повтор доставки][loggerApi] | [RabbitMQ и DLQ][flow] | [SC-003][sc3] | [Очереди и журнал][load] |
| Notification · события резерва и возврата | | | | [SC-004][sc4] | [Очередь][queues] |
| Terminal Simulator · непрерывный режим | | [Старт и остановка][terminal] | | | [5 TPS][load] |
| Merchant Acquirer · сбой внешнего сервиса | | [Ответ 502][merchant] | | | |
| Dashboard · статистика и последние операции | | [Контракты][dashboard] | | | |

## 3. Карта рисков

Вероятность оцениваю по условиям возникновения ошибки. Влияние считаю критическим при прямой потере денег, высоким при необоснованном отказе или потере данных для сверки. Повторяемость на учебной сборке с дефектами характеризует воспроизводимость, а не частоту сбоев обычной сборки.

| Событие и последствие | Вероятность | Влияние | Обоснование | Проверка |
|---|---|---|---|---|
| При отказе `51` создаётся резерв, баланс уходит в минус | Средняя | Критическое | Проверка средств и запись резерва затрагивают разные сервисы. | [Решение][authUnit], [SC-002][sc2] |
| Повтор возврата дважды зачисляет деньги | Средняя | Критическое | После потери ответа клиент может повторить запрос с тем же RRN. | [API][reserve], [SC-004][sc4] |
| Отказ `61` расходует лимит и блокирует следующую покупку | Средняя | Высокое | Одна операция обновляет сразу два счётчика в PostgreSQL. | [Граница 100][limits], [SC-003][sc3] |
| Отказ пропадает из Logger, поддержка не может восстановить историю | Средняя | Высокое | Потребитель записывает результат асинхронно, и ответ Gateway не подтверждает доставку. | [Доставка][flow], [SC-003][sc3] |
| При сбое Bin Lookup корректная покупка отклоняется | Низкая | Высокое | При недоступности справочника Switch может определить эмитента по BIN. | [SC-005][sc5] |
| Два одновременных резерва превышают остаток | Средняя | Критическое | Оба запроса могут прочитать один исходный баланс до записи резерва. | Не закрыт, [проверки карты][card] последовательны. |

## 4. Сводка дефектов практики 7

На [сборке с дефектами][bugs] упали 3 из 5 сценариев. В SC-003 нашли две независимые ошибки. На обычной сборке [все пять сценариев прошли][run7].

| Severity | Дефект | Ответ | Данные | Асинхронный след |
|---|---|---|---|---|
| Критическая | [BR-001][br1] | Отказ `51` верен | Создан резерв, баланс −1 | Лишнее событие резерва |
| Критическая | [BR-004][br4] | Повтор дал 200 вместо 409 | Два возврата, баланс 12 000 вместо 10 000 | Два события возврата |
| Высокая | [BR-002][br2] | Отказ `61` верен | Дневной и месячный расходы выросли на 1 500 | |
| Высокая | [BR-003][br3] | Отказ `61` верен | | Через 5 с запись отсутствует в Logger |

Итого 2 критических и 2 высоких дефекта. В одном случае ошибочен ответ, в трёх нарушено состояние данных, в трёх — асинхронный след. BR-004 затрагивает все три звена и учитывается как один дефект.

## 5. Метрики

### Allure и история прогонов

Локально прошли 84 модульных теста и 5 E2E-сценариев. В [отчёте Switch с графиком Trend](img/allure.png) оба запуска завершились с результатом 43 из 43. Перед генерацией второго отчёта в `target/allure-results/history` перенесена история первого.

Для [Java-сервисов](../../.github/workflows/ci.yml) и [E2E](../../.github/workflows/e2e-tests.yml) настроена [публикация отчётов](../../.github/actions/allure/action.yml) даже при падении тестов. Для каждого модуля история восстанавливается из предыдущего артефакта той же ветки. Срок хранения `allure-report-<модуль>` и `allure-history-<модуль>` — 30 дней. На момент проверки [запусков Actions для lab8](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions?query=branch%3Alab8) ещё нет. Публикация и перенос истории между запусками в GitHub требуют проверки после отправки ветки.

### Покрытие ветвей по JaCoCo

Ссылки в ячейках ведут на исходные артефакты CI. Для каждого модуля взят итоговый счётчик `BRANCH` из `jacoco.xml`. Доля пройденных ветвей равна `covered / (covered + missed)`.

| Запуск CI | Gateway | Switch | Authorization | Card Management |
|---|---:|---:|---:|---:|
| [№ 3 · practice-4-grigoreva](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/48652026201) | [8,43%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/48652026201/artifacts/16458942053) | [76,39%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/48652026201/artifacts/16458697283) | [15,74%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/48652026201/artifacts/16459081890) | [6,85%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/48652026201/artifacts/16456883093) |
| [№ 5 · lab5](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335755) | [8,43%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335755/artifacts/17156168096) | [76,39%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335755/artifacts/17156362701) | [15,74%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335755/artifacts/17157567529) | [6,85%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50143335755/artifacts/17156967056) |
| [№ 6 · lab6](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50152019700) | [8,43%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50152019700/artifacts/17161841767) | [76,39%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50152019700/artifacts/17162356389) | [15,74%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50152019700/artifacts/17162605792) | [6,85%](https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50152019700/artifacts/17160283211) |

Во всех трёх запусках результаты одинаковы. Gateway покрывает 14 из 166 ветвей, Switch — 55 из 72, Authorization — 17 из 108, Card Management — 15 из 219. Прогоны API и интеграционных тестов в этот замер модульных тестов не входят. В Switch у `AuthorizationClient` пропущены 5 из 18 ветвей, в `CardServiceImpl` — 30 из 32. В Gateway у `TransactionRequestValidator` не пройдены 6 из 20 ветвей. Приоритет для следующей проверки — состояние денег после сбоя или повтора. Даже высокий процент в Switch сам по себе не обнаружит двойное зачисление, если тест не сверяет итоговый баланс.

### Нагрузочный smoke

В [измерительной фазе][load] за 305 с прошла 1 521 покупка при заданных 5 TPS. Клиент измерил 4,987 TPS и p95 109,9 мс, Gateway — 4,986 TPS и p95 107,1 мс. Ошибок 0%, в Logger подтверждена каждая операция, [Ready оставался нулевым][queues]. Стенд выдержал заданный поток обычных покупок. Вывод ограничен этим профилем.

## 6. Что осталось непроверенным

| Пробел | Почему остался | Остаточный риск |
|---|---|---|
| Параллельное резервирование последних средств | На нагрузке использовались 50 карт с большим запасом, в SC-002 выполнена одна покупка | Две операции могут одновременно получить одобрение и увести баланс в минус. |
| Доставка после длительной остановки Logger | В smoke все потребители работали, в [интеграционном тесте][flow] проверялась обработка некорректного сообщения | При восстановлении возможны пропуски или повторная запись транзакций. |
| Отображение отказов в Web Dashboard | [Контракты Dashboard][dashboard] проверяют JSON, браузерный сценарий не запускался | Пользователь может увидеть неверный статус при корректной записи в Logger. |
| Маскирование PAN в журналах всех сервисов | В E2E проверялись операции и уведомления. Сплошной проверки логов на полный номер карты не было | При ошибке зависимости полный PAN может попасть в диагностический журнал. |

## 7. Рекомендации

1. **Конкурентное списание.** Одновременно отправить две покупки по 700 при балансе 1 000 и лимите выше 1 400. Проверить одно одобрение, один отказ, один резерв и остаток 300. Это выявит гонку между проверкой и списанием.
2. **Потеря или дубль следа.** Приостановить Logger, отправить известный набор покупок и отказов, возобновить потребление и сверить записи по терминалу и STAN. Проверка одной записи на каждую операцию после опустошения очереди обнаружит потери и дубли.
3. **Ошибки интерфейса.** После SC-003 найти отказ в Dashboard и сверить статус, сумму и время с Logger. Так можно обнаружить ошибку отображения даже при правильном ответе API.
4. **Раскрытие PAN.** Выполнить успешную покупку и отказ на карте с известным тестовым PAN и проверить журналы сервисов на точное совпадение полного номера. Такая проверка выявит путь утечки до выпуска.

[plan]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab2/docs/practic2/test-strategy.md
[api]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/docs/practice-5/api-test-report.md
[e2e]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java
[validator]: ../../services/gateway/src/test/java/com/processing/gateway/validation/TransactionRequestValidatorTest.java
[route]: ../../services/switch/src/test/java/com/processing/service/RouteServiceTest.java
[issuer]: ../../services/card-management/src/test/java/com/processing/cardmanagement/services/BinIssuerServiceImplTest.java
[authUnit]: ../../services/authorization/src/test/java/com/processing/authorization/services/AuthServiceImplTest.java
[card]: ../../services/card-management/src/test/java/com/processing/cardmanagement/models/CardTest.java
[loggerUnit]: ../../services/switch/src/test/java/com/processing/service/LoggerClientTest.java
[load]: load-report.md
[queues]: img/rabbitmq-queues.png
[bugs]: ../practice-7/e2e-report.md
[run7]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/actions/runs/50159590329
[flow]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab6/services/transaction-logger/src/test/java/com/processing/transactionlogger/TransactionFlowIT.java
[repository]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab6/services/card-management/src/test/java/com/processing/cardmanagement/repositories/CardRepositoryIT.java
[limits]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab6/services/authorization/src/test/java/com/processing/authorization/repositories/LimitUsageRepositoryIT.java
[gateway]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/GatewayTest.java
[rate]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/RateLimitIT.java
[routing]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/RoutingTest.java
[bins]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/BinsTest.java
[authApi]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/AuthorizationTest.java
[reserve]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/ReservationsTest.java
[loggerApi]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/LoggerTest.java
[terminal]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/ContinuousSimulatorTest.java
[dashboard]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/DashboardTest.java
[sc1]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java#L48
[sc2]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java#L54
[sc3]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java#L59
[sc4]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java#L66
[sc5]: ../../services/e2e-tests/src/test/java/com/processing/e2e/tests/Practice7E2eTest.java#L89
[br1]: ../practice-7/e2e-report.md#br-001-при-отказе-51-система-резервирует-сумму-покупки-и-уводит-баланс-в-минус
[br2]: ../practice-7/e2e-report.md#br-002-при-отказе-61-отклонённая-сумма-увеличивает-дневной-и-месячный-расход
[br3]: ../practice-7/e2e-report.md#br-003-отказ-61-отсутствует-в-журнале-транзакций-спустя-5-секунд
[br4]: ../practice-7/e2e-report.md#br-004-повторный-rollback-с-тем-же-rrn-зачисляет-сумму-второй-раз
[merchant]: https://github.com/LektonSoftwareTestingCourse/PracticSvetlanaGrigoreva/blob/lab5/services/api-tests/src/test/java/com/processing/api/HttpStatusContractsIT.java#L138-L145
