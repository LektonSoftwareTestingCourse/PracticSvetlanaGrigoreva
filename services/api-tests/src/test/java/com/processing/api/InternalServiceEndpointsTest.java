package com.processing.api;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class InternalServiceEndpointsTest {
    static Stream<Arguments> healthEndpoints() {
        return Stream.of(Arguments.of(CARDS,"card-management"),Arguments.of(SWITCH,"switch"),
                Arguments.of(AUTH,"authorization"),Arguments.of(LOGGER,"transaction-logger"),
                Arguments.of(MERCHANT,"merchant-acquirer-simulator"),Arguments.of(TERMINAL,"terminal-simulator"));
    }

    @ParameterizedTest @MethodSource("healthEndpoints")
    void serviceHealth(RequestSpecification specification,String service) {
        // given — HealthController of each service involved in routing/authorization/logging/simulation
        var request=given().spec(specification);
        // when
        Response response=request.when().get("/health");
        // then
        response.then().statusCode(200).contentType("application/json")
                .body("status",equalTo("ok")).body("service",equalTo(service));
    }

    @Test void binLookupUsedByAuthorization() {
        // given — BinLookupController.BIN_TABLE and Authorization BinLookupClient
        var request=given().spec(BIN);
        // when
        Response response=request.when().get("/api/bin/400000");
        // then
        response.then().statusCode(200).body("bin",equalTo("400000"))
                .body("issuerId",equalTo("ISS001")).body("issuerName",equalTo("Test Bank 1"));
    }
}
