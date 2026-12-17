package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;

class GatewayTest {
    @Test void healthContract() {
        // given — docs/api-spec.md §1
        var request = given().spec(GATEWAY);
        // when
        Response response = request.when().get("/health");
        // then
        response.then().statusCode(200).contentType("application/json")
                .body(matchesJsonSchemaInClasspath("schemas/health.json"))
                .body("service", equalTo("gateway")).body("version", equalTo("1.0.0"));
    }

    static Stream<Arguments> invalidRequests() {
        List<Arguments> cases = new ArrayList<>();
        for (String field : List.of("mti", "stan", "pan", "processingCode", "currencyCode",
                "terminalId", "merchantId", "mcc", "acquirerId")) {
            for (Object value : Arrays.asList(null, "", " "))
                cases.add(Arguments.of(field, value, "Field '"+field+"' is required"));
        }
        cases.add(Arguments.of("amount", null, "Field 'amount' is required"));
        cases.add(Arguments.of("transmissionDateTime", null, "Field 'transmissionDateTime' is required"));
        for (Object amount : List.of(-1, 0)) cases.add(Arguments.of("amount", amount, "Field 'amount' must be > 0"));
        for (String pan : List.of("1".repeat(15), "1".repeat(17), "A".repeat(16)))
            cases.add(Arguments.of("pan", pan, "Field 'pan' must be exactly 16 digits"));
        for (String c : List.of("64", "6430"))
            cases.add(Arguments.of("currencyCode", c, "Field 'currencyCode' must be exactly 3 characters"));
        for (String mcc : List.of("541", "54111", "ABCD"))
            cases.add(Arguments.of("mcc", mcc, "Field 'mcc' must be exactly 4 digits"));
        for (String mti : List.of("010", "01000", "0200", "ABCD"))
            cases.add(Arguments.of("mti", mti, "Field 'mti' must be '0100'"));
        return cases.stream();
    }

    @ParameterizedTest(name="{0}={1}") @MethodSource("invalidRequests")
    void rejectsOneInvalidField(String field, Object value, String message) {
        // given — TransactionRequestValidator.validate, one invalid class per invocation
        var body = Data.auth(Data.pan()); body.put(field, value);
        var request = given().spec(GATEWAY).body(body);
        // when
        Response response = request.when().post("/api/transactions");
        // then
        response.then().statusCode(400).body("error", equalTo("VALIDATION_ERROR"))
                .body("message", equalTo(message)).body("serviceName", equalTo("gateway"))
                .body("timestamp", notNullValue()).body("retryAfterMs", nullValue());
    }

    @ParameterizedTest @ValueSource(strings={"{", "[]", "null"})
    void malformedBody(String body) {
        // given — TransactionValidationFilter
        var request = given().spec(GATEWAY).body(body);
        // when
        Response response = request.when().post("/api/transactions");
        // then
        error(response, 400, "gateway", "Request body");
    }

    @Test void approvedThroughGatewayReachesSearch() {
        // given — docs/api-spec.md §3; RouteService -> asynchronous logger
        String pan = activeCard(10000, 10000, 100000, "ACTIVE");
        var body = Data.auth(pan); body.remove("issuerId");
        var request = given().spec(GATEWAY).body(body);
        // when
        Response response = request.when().post("/api/transactions");
        // then
        response.then().statusCode(200).body("status", equalTo("APPROVED"))
                .body("responseCode", equalTo("00")).body("stan", equalTo(body.get("stan")))
                .body("rrn", matchesPattern("[0-9]{12}")).body("authCode", matchesPattern("[A-Z0-9]{6}"))
                .body("declineReason", nullValue()).body("processingTimeMs", greaterThanOrEqualTo(0));
        appears(pan, (String)body.get("stan"));
        given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200)
                .body("availableBalance", equalTo(9900));
    }
}
