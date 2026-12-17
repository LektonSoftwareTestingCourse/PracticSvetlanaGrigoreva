package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SimulatorTest {
    @ParameterizedTest @ValueSource(strings={"normal","mixed","high_value","night_time","declines_test"})
    void terminalScenarios(String scenario) {
        // given — TerminalScenario; explicit status/balance prep through API
        activeCard(100000000,10000000,100000000,"ACTIVE");
        activeCard(0,10000000,100000000,"ACTIVE");
        activeCard(100000000,10000000,100000000,"BLOCKED");
        var request=given().spec(GATEWAY).body(Map.of("count",1,"scenario",scenario,"tps",1));
        // when
        Response response=request.when().post("/api/simulator/terminal/run");
        // then
        response.then().statusCode(200).body("totalSubmitted",equalTo(1)).body("transactions",hasSize(1))
                .body("transactions[0].status",oneOf("APPROVED","DECLINED"));
        assertEquals(1,response.jsonPath().getInt("approved")+response.jsonPath().getInt("declined"));
    }

    @ParameterizedTest @ValueSource(strings={"grocery","electronics","restaurant","travel"})
    void merchantScenarios(String scenario) {
        // given — api-spec §4 and SimulatorRequest
        activeCard(100000000,10000000,100000000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("count",1,"scenario",scenario,"tps",1));
        // when
        Response response=request.when().post("/api/simulator/merchant/run");
        // then
        response.then().statusCode(200).body("totalSubmitted",equalTo(1)).body("transactions",hasSize(1))
                .body("elapsedMs",greaterThanOrEqualTo(0));
        assertEquals(1,response.jsonPath().getInt("approved")+response.jsonPath().getInt("declined"));
    }

    @ParameterizedTest @CsvSource({"terminal,terminal-simulator", "merchant,Merchant acquirer simulator"})
    void invalidCount(String domain,String service) {
        // given — @Min(1), only count invalid
        var request=given().spec(GATEWAY).body(Map.of("count",0,"scenario",domain.equals("terminal")?"normal":"grocery","tps",1));
        // when
        Response response=request.when().post("/api/simulator/"+domain+"/run");
        // then
        error(response,400,service,"count");
    }

    @Test void feeNotFound() {
        // given — fee endpoint is routed by /api/simulator/merchant/**
        var body=Data.auth(Data.pan());
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/simulator/merchant/fee");
        // then
        error(response,404,"Merchant acquirer simulator","");
        response.then().body("error",equalTo("Resource not found"));
    }

    @Test void merchantListIsNotRoutedByGateway() {
        // given — route has singular /merchant/**, controller has plural /merchants
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().get("/api/simulator/merchants");
        // then — explicit discrepancy, do not silently claim endpoint is exposed
        response.then().statusCode(404).body("path",equalTo("/api/simulator/merchants"));
        given().spec(MERCHANT).when().get("/api/simulator/merchants").then().statusCode(200)
                .body("size()",greaterThanOrEqualTo(1));
    }
}
