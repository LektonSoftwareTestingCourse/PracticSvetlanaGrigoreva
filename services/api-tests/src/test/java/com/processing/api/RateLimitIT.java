package com.processing.api;

import static io.restassured.RestAssured.given;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.*;

import com.processing.api.support.*;

import io.restassured.response.Response;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Duration;
import java.util.UUID;

/** Separate Gateway uses capacity=1, refill=1, so no load flood is necessary. */
@EnabledIfSystemProperty(named = "api.rate", matches = ".+")
class RateLimitIT {
    @Test
    void exhaustedBucketReturns429AndRecovers() {
        // given — TransactionRateLimitFilter; invalid MTI consumes a token before validation
        var specification =
                Api.rateGateway().header("X-Forwarded-For", "lab5-" + UUID.randomUUID());
        var body = Data.auth(Data.pan());
        body.put("mti", "0200");
        given().spec(specification)
                .body(body)
                .when()
                .post("/api/transactions")
                .then()
                .statusCode(400)
                .body("error", equalTo("VALIDATION_ERROR"))
                .body("serviceName", equalTo("gateway"));
        // when - consume the next token before the first refill
        await().atMost(Duration.ofSeconds(3))
                .pollInterval(Duration.ofMillis(20))
                .untilAsserted(
                        () -> {
                            Response response =
                                    given().spec(specification)
                                            .body(body)
                                            .when()
                                            .post("/api/transactions");
                            // then - TransactionRateLimitFilter rejects this client and recovers
                            // after refill
                            response.then()
                                    .statusCode(429)
                                    .header("Retry-After", equalTo("1"))
                                    .body("error", equalTo("RATE_LIMIT_EXCEEDED"))
                                    .body("message", equalTo("Too many requests. Try again later."))
                                    .body("retryAfterMs", equalTo(1000));
                        });
        await().atMost(Duration.ofSeconds(3))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(
                        () ->
                                given().spec(specification)
                                        .body(body)
                                        .when()
                                        .post("/api/transactions")
                                        .then()
                                        .statusCode(400)
                                        .body("message", equalTo("Field 'mti' must be '0100'"))
                                        .body("serviceName", equalTo("gateway")));
    }
}
