package com.processing.e2e.tests;

import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import org.awaitility.core.ConditionTimeoutException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static io.restassured.RestAssured.given;
import static java.util.Map.entry;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

public class Practice7E2eTest {
    private static final String GATEWAY = System.getProperty("gateway", "http://localhost:8080");
    private static final AtomicInteger NEXT_STAN = new AtomicInteger(ThreadLocalRandom.current().nextInt(1_000_000));
    private static final int BALANCE = 10_000;

    private record Payment(String pan, String stan, String terminalId, int amount, JsonPath response) {
        String rrn() {
            return response.getString("rrn");
        }
    }

    @BeforeClass
    public void waitForStack() {
        await().atMost(90, SECONDS).pollInterval(2, SECONDS).ignoreExceptions()
                .until(() -> given().baseUri(GATEWAY).get("/health").statusCode() == 200);
    }

    @Test(description = "SC-001. Покупка APPROVED")
    public void purchaseIsApproved() throws SQLException {
        Payment payment = purchase(createCard(50_000), 1_500);
        checkApproved(payment);
    }

    @Test(description = "SC-002. Недостаточно средств")
    public void insufficientFunds() throws SQLException {
        checkDeclined(purchase(createCard(50_000), 10_001), "51", "INSUFFICIENT_FUNDS");
    }

    @Test(description = "SC-003. Превышен дневной лимит")
    public void dailyLimitExceeded() throws SQLException {
        String pan = createCard(1_000);
        assertEquals(count("SELECT count(*) FROM limit_usage WHERE pan=?", pan), 0);
        checkDeclined(purchase(pan, 1_500), "61", "EXCEEDS_AMOUNT_LIMIT");
    }

    @Test(description = "SC-004. Повторный возврат по тому же rrn")
    public void rollbackOnlyOnce() throws SQLException {
        Payment payment = purchase(createCard(50_000), 2_000);
        checkApproved(payment);
        String path = "/api/cards/" + payment.pan + "/rollback";
        var body = Map.of("rrn", payment.rrn(), "pan", payment.pan, "amount", payment.amount);
        JsonPath first = post(path, body).then().statusCode(200).extract().jsonPath();
        assertEquals(first.getInt("availableBalance"), BALANCE);
        assertEquals(balance(payment.pan), BALANCE, "availableBalance после возврата");
        Response repeat = post(path, body);
        SoftAssert checks = new SoftAssert();
        checks.assertEquals(balance(payment.pan), BALANCE, "availableBalance после повтора");
        checks.assertEquals(repeat.statusCode(), 409, "HTTP повторного возврата");
        checks.assertEquals(repeat.jsonPath().getString("error"), "RollbackAlreadySatisfiedException");
        checks.assertEquals(count("SELECT count(*) FROM reservations WHERE pan=? AND rrn=? AND status='ROLLED_BACK'",
                payment.pan, payment.rrn()), 1, "reservations");
        checks.assertEquals(count("SELECT count(*) FROM reservation_rollbacks WHERE pan=? AND rrn=?",
                payment.pan, payment.rrn()), 1, "reservation_rollbacks");
        checks.assertEquals(awaitNotification(payment, "CardServiceRollbackEvent"), 1, "CardServiceRollbackEvent");
        checkTrace(payment);
        checks.assertAll();
    }

    @Test(description = "SC-005. Авторизация при недоступности Bin Lookup")
    public void binLookupUnavailable() throws Exception {
        String pan = createCard(50_000);
        String bin = System.getProperty("bin.container", "smp-bin-lookup");
        assertEquals(docker("inspect", "-f", "{{.State.Health.Status}}", bin), "healthy");
        try {
            docker("stop", bin);
            assertEquals(docker("inspect", "-f", "{{.State.Running}}", bin), "false");
            checkApproved(purchase(pan, 500));
        } finally {
            docker("start", bin);
            await("Bin Lookup").atMost(90, SECONDS).pollInterval(2, SECONDS)
                    .until(() -> "healthy".equals(docker("inspect", "-f", "{{.State.Health.Status}}", bin)));
        }
    }

    private String docker(String... args) throws IOException, InterruptedException {
        var command = new ArrayList<>(List.of("docker"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        assertEquals(process.waitFor(), 0, output);
        return output;
    }

    private void checkDeclined(Payment payment, String code, String reason) throws SQLException {
        assertEquals(payment.response.getString("status"), "DECLINED");
        assertEquals(payment.response.getString("responseCode"), code);
        assertEquals(payment.response.getString("declineReason"), reason);
        assertNull(payment.rrn());
        assertNull(payment.response.getString("authCode"));
        SoftAssert checks = new SoftAssert();
        checks.assertEquals(balance(payment.pan), BALANCE, "availableBalance");
        checks.assertEquals(count("SELECT count(*) FROM reservations WHERE pan=?", payment.pan), 0, "reservations");
        if ("61".equals(code)) {
            checks.assertEquals(count("SELECT count(*) FROM limit_usage WHERE pan=?", payment.pan), 0, "limit_usage");
        }
        try {
            checkTrace(payment);
        } catch (ConditionTimeoutException error) {
            checks.fail(error.getMessage());
        }
        checks.assertEquals(count("SELECT count(*) FROM card_notifications WHERE payload->>'pan'=? "
                + "AND event_type='CardServiceReserveEvent'", payment.pan), 0, "CardServiceReserveEvent");
        checks.assertAll();
    }

    private String createCard(int dailyLimit) {
        JsonPath card = post("/api/cards", Map.of(
                "bin", "400000", "cardholderName", "SVETLANA GRIGOREVA", "currencyCode", "643",
                "initialBalance", BALANCE, "dailyLimit", dailyLimit, "monthlyLimit", 500_000))
                .then().statusCode(201).extract().jsonPath();
        assertEquals(card.getString("status"), "ACTIVE");
        assertEquals(card.getInt("availableBalance"), BALANCE);
        return card.getString("pan");
    }

    private Payment purchase(String pan, int amount) {
        String stan = "%06d".formatted(NEXT_STAN.getAndIncrement() % 1_000_000);
        String terminal = "T7" + stan;
        var body = Map.ofEntries(
                entry("mti", "0100"), entry("stan", stan), entry("pan", pan), entry("processingCode", "000000"),
                entry("amount", amount), entry("currencyCode", "643"), entry("terminalId", terminal),
                entry("transmissionDateTime", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()),
                entry("merchantId", "MERCH0000000001"), entry("mcc", "5411"), entry("acquirerId", "ACQ001"));
        JsonPath result = post("/api/transactions", body).then().statusCode(200).extract().jsonPath();
        assertEquals(result.getString("stan"), stan);
        return new Payment(pan, stan, terminal, amount, result);
    }

    private Response post(String path, Map<String, ?> body) {
        Response result = given().baseUri(GATEWAY).contentType("application/json").body(body).post(path);
        System.out.printf("%s %s -> %d %s%n", path, body, result.statusCode(), result.asString());
        return result;
    }

    private void checkApproved(Payment payment) throws SQLException {
        assertEquals(payment.response.getString("status"), "APPROVED");
        assertEquals(payment.response.getString("responseCode"), "00");
        assertTrue(payment.rrn().matches("[0-9]{12}"), "rrn");
        assertTrue(payment.response.getString("authCode").matches("[A-Z0-9]{6}"), "authCode");
        assertEquals(balance(payment.pan), BALANCE - payment.amount, "availableBalance");
        assertEquals(count("SELECT count(*) FROM reservations WHERE pan=? AND rrn=? "
                + "AND status='RESERVED' AND reservation_amount=?", payment.pan, payment.rrn(), payment.amount), 1);
        checkTrace(payment);
        assertEquals(awaitNotification(payment, "CardServiceReserveEvent"), 1, "CardServiceReserveEvent");
    }

    private int balance(String pan) {
        return given().baseUri(GATEWAY).get("/api/cards/{pan}", pan)
                .then().statusCode(200).extract().jsonPath().getInt("availableBalance");
    }

    private void checkTrace(Payment payment) {
        await("Logger " + payment.stan).atMost(5, SECONDS).untilAsserted(() -> {
            JsonPath log = given().baseUri(GATEWAY).queryParam("stan", payment.stan).queryParam("pan", payment.pan)
                    .get("/api/transactions/search").then().statusCode(200).extract().jsonPath();
            assertEquals(log.getInt("total"), 1, "transactions");
            assertEquals(log.getString("transactions[0].pan"), payment.pan);
            assertEquals(log.getString("transactions[0].stan"), payment.stan);
            assertEquals(log.getString("transactions[0].terminalId"), payment.terminalId);
            assertEquals(log.getInt("transactions[0].amount"), payment.amount);
            assertEquals(log.getString("transactions[0].issuerId"), "ISS001");
            for (String field : new String[]{"status", "rrn", "authCode", "declineReason"}) {
                assertEquals(log.getString("transactions[0]." + field), payment.response.getString(field), field);
            }
        });
    }

    private int awaitNotification(Payment payment, String event) {
        return await(event).atMost(5, SECONDS).until(() ->
                count("SELECT count(*) FROM card_notifications WHERE event_type=? "
                        + "AND payload->>'pan'=? AND payload->>'rrn'=? AND (payload->>'amount')::numeric=?",
                        event, payment.pan, payment.rrn(), payment.amount), matches -> matches > 0);
    }

    private int count(String sql, Object... args) throws SQLException {
        String url = "jdbc:postgresql://localhost:" + System.getProperty("db.port", "5432")
                + "/" + System.getenv().getOrDefault("DB_NAME", "smp_db");
        try (var db = DriverManager.getConnection(url, System.getenv().getOrDefault("DB_USER", "smp_user"),
                System.getenv().getOrDefault("DB_PASSWORD", "smp_password"));
             var statement = db.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        }
    }
}
