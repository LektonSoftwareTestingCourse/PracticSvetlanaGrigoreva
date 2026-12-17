package com.processing.api;

import static com.processing.api.support.Api.*;

import static io.restassured.RestAssured.given;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.*;

import com.processing.api.support.*;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Explicit isolated-stack stage, never selected by default Surefire *Test patterns. */
@EnabledIfSystemProperty(named = "api.isolatedOutages", matches = "true")
class OutageContractsIT {
    private static void compose(String action, String service) throws Exception {
        boolean gateway = Set.of("gateway", "gateway-rate").contains(service);
        if (gateway
                ? !action.equals("restart")
                : !Set.of("postgres", "rabbitmq", "switch").contains(service))
            throw new IllegalArgumentException(service);
        Path root = Path.of(System.getProperty("api.projectRoot")).toAbsolutePath().normalize();
        if (!Files.isRegularFile(root.resolve("compose.api-tests.yaml")))
            throw new IllegalStateException("No isolated Compose file");
        var command =
                new ArrayList<>(
                        List.of(
                                "docker",
                                "compose",
                                "-p",
                                "smp-lab5",
                                "-f",
                                root.resolve("compose.api-tests.yaml").toString()));
        if (action.equals("stop")) command.addAll(List.of("stop", service));
        else if (action.equals("start"))
            command.addAll(
                    List.of("up", "-d", "--no-deps", "--wait", "--wait-timeout", "120", service));
        else if (action.equals("restart")) command.addAll(List.of("restart", "--no-deps", service));
        else throw new IllegalArgumentException(action);
        Process process = new ProcessBuilder(command).directory(root.toFile()).inheritIO().start();
        if (!process.waitFor(150, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Compose timeout");
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, process.exitValue(), command.toString());
    }

    private static void waitForSwitchDown(RequestSpecification gateway) {
        await().ignoreExceptions()
                .atMost(Duration.ofSeconds(60))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(
                        () ->
                                given().spec(gateway)
                                        .when()
                                        .get("/health")
                                        .then()
                                        .statusCode(503)
                                        .body("status", equalTo("degraded"))
                                        .body("service", equalTo("gateway"))
                                        .body("services.switch", equalTo("unavailable")));
    }

    @Test
    void switchDnsFailure() throws Exception {
        // given - Docker removes the DNS entry. Restart Gateway to discard its cached Switch
        // address.
        String pan = activeCard(1000, 1000, 10000, "ACTIVE");
        var request = given().spec(GATEWAY).body(Data.auth(pan));
        try {
            compose("stop", "switch");
            compose("restart", "gateway");
            waitForSwitchDown(GATEWAY);

            // when
            Response response = request.when().post("/api/transactions");

            // then - D20: UnknownHostException is absent from DownstreamExceptionUtils.
            response.then()
                    .statusCode(500)
                    .contentType("application/json")
                    .body("status", equalTo(500))
                    .body("error", equalTo("Internal Server Error"))
                    .body("path", equalTo("/api/transactions"))
                    .body("timestamp", notNullValue())
                    .body("requestId", not(emptyOrNullString()));
            given().spec(CARDS)
                    .when()
                    .get("/api/cards/" + pan)
                    .then()
                    .statusCode(200)
                    .body("availableBalance", equalTo(1000));
        } finally {
            compose("start", "switch");
            await().atMost(Duration.ofSeconds(60))
                    .pollInterval(Duration.ofMillis(500))
                    .untilAsserted(
                            () ->
                                    given().spec(GATEWAY)
                                            .when()
                                            .get("/health")
                                            .then()
                                            .statusCode(200)
                                            .body("status", equalTo("ok"))
                                            .body("services.switch", equalTo("ok")));
        }
    }

    @Test
    void connectionRefusedOpensCircuit() throws Exception {
        // given - CircuitBreakerFilter uses a threshold of 3, open duration 10 seconds.
        // The second Gateway has a closed TCP port for Switch and a fresh breaker on restart.
        var gateway = Api.rateGateway();
        compose("restart", "gateway-rate");
        waitForSwitchDown(gateway);
        var body = Data.auth(Data.pan());
        for (int i = 0; i < 3; i++) {
            var failure =
                    given().spec(gateway)
                            .header("X-Forwarded-For", UUID.randomUUID().toString())
                            .body(body)
                            .when()
                            .post("/api/transactions");
            failure.then()
                    .statusCode(503)
                    .header("Retry-After", nullValue())
                    .body("error", equalTo("SERVICE_UNAVAILABLE"))
                    .body("serviceName", equalTo("switch"))
                    .body("message", equalTo("Switch service is temporarily unavailable"));
        }

        // when - another client has its own rate bucket but shares the same Switch circuit
        var rejected =
                given().spec(gateway)
                        .header("X-Forwarded-For", UUID.randomUUID().toString())
                        .body(body)
                        .when()
                        .post("/api/transactions");

        // then
        rejected.then()
                .statusCode(503)
                .header("Retry-After", equalTo("10"))
                .body("error", equalTo("SERVICE_UNAVAILABLE"))
                .body("serviceName", equalTo("switch"))
                .body("message", equalTo("switch service is temporarily unavailable"));
    }

    @Test
    void brokerFailureRollsBackAndNeverAppears() throws Exception {
        // given — RouteService rolls back APPROVED if LoggerClient cannot publish
        String pan = activeCard(1000, 1000, 10000, "ACTIVE");
        var body = Data.auth(pan);
        try {
            compose("stop", "rabbitmq");
            // when — direct Switch isolates broker handling from Gateway's circuit state
            Response response = given().spec(SWITCH).body(body).when().post("/api/internal/route");
            // then
            response.then()
                    .statusCode(200)
                    .body("status", equalTo("DECLINED"))
                    .body("responseCode", equalTo("96"))
                    .body("declineReason", equalTo("System error"))
                    .body("rrn", nullValue())
                    .body("authCode", nullValue());
            await().atMost(Duration.ofSeconds(10))
                    .pollInterval(Duration.ofMillis(200))
                    .untilAsserted(
                            () ->
                                    given().spec(CARDS)
                                            .when()
                                            .get("/api/cards/" + pan)
                                            .then()
                                            .statusCode(200)
                                            .body("availableBalance", equalTo(1000)));
            absent(pan);
        } finally {
            compose("start", "rabbitmq");
        }
        // Verify again after recovery: a delayed publish must not log a rolled-back approval.
        absent(pan);
    }

    private static void absent(String pan) {
        await().during(Duration.ofSeconds(3))
                .atMost(Duration.ofSeconds(8))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(
                        () ->
                                given().spec(LOGGER)
                                        .queryParam("pan", pan)
                                        .when()
                                        .get("/api/transactions/search")
                                        .then()
                                        .statusCode(200)
                                        .body("total", equalTo(0))
                                        .body("transactions", hasSize(0)));
    }

    @Test
    void loggerDatabaseUnavailable() throws Exception {
        // given - D21: failure to open a JPA transaction reaches handleInternalError.
        // HttpStatusContractsIT separately covers DataAccessException -> 503 and retryAfterMs=1000.
        var tx = Data.transaction();
        try {
            compose("stop", "postgres");

            // when
            Response write = store(tx);
            var reads = new LinkedHashMap<String, Response>();
            for (String path :
                    List.of(
                            "/api/transactions/search",
                            "/api/transactions/export",
                            "/api/dashboard/stats",
                            "/api/dashboard/recent",
                            "/api/dashboard/charts",
                            "/health")) {
                reads.put(path, given().spec(LOGGER).when().get(path));
            }

            // then
            assertTransactionFailure(write);
            for (var entry : reads.entrySet()) {
                org.junit.jupiter.api.Assertions.assertEquals(
                        500, entry.getValue().statusCode(), entry.getKey());
                assertTransactionFailure(entry.getValue());
            }
        } finally {
            compose("start", "postgres");
            await().atMost(Duration.ofSeconds(40))
                    .pollInterval(Duration.ofMillis(500))
                    .untilAsserted(
                            () ->
                                    given().spec(LOGGER)
                                            .when()
                                            .get("/health")
                                            .then()
                                            .statusCode(200)
                                            .body("status", equalTo("ok")));
        }
    }

    private void assertTransactionFailure(Response response) {
        error(response, 500, "transaction-logger", "Unexpected transaction logger error");
        response.then()
                .body("error", equalTo("Internal server error"))
                .body("retryAfterMs", equalTo("0"));
    }
}
