package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.awaitility.Awaitility.await;

class RemainingContractsTest {
    @ParameterizedTest @ValueSource(strings={"search","export"})
    void bothTransactionReadsValidate(String endpoint) {
        // given — both controllers use @Valid TransactionFilter
        var request=given().spec(GATEWAY).queryParam("limit",0);
        // when
        Response response=request.when().get("/api/transactions/"+endpoint);
        // then
        error(response,400,"transaction-logger","limit");
    }

    @Test void invalidChartRange() {
        // given — ChartRangeValidator, inversion is an object validation error (D04)
        var request=given().spec(GATEWAY).queryParams("from","2026-12-02T00:00:00Z","to","2026-12-01T00:00:00Z");
        // when
        Response response=request.when().get("/api/dashboard/charts");
        // then
        error(response,400,"transaction-logger","");
        response.then().body("error",equalTo("Validation error"));
    }

    @Test void invalidDeletePan() {
        // given — CardController.deleteCard @Pan
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().delete("/api/cards/123");
        // then
        error(response,400,"card-management","16 digits");
    }

    @ParameterizedTest @ValueSource(strings={"dailyLimit","monthlyLimit"})
    void zeroLimits(String field) {
        // given — @NotNegative includes zero
        var body=Data.card(); body.put(field,0);
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/cards");
        // then
        response.then().statusCode(201).body(field,equalTo(0)).body("pan",matchesPattern("[0-9]{16}"));
    }

    @Test void patchLimitCombination() {
        // given — Card.patched checks monthlyLimit >= dailyLimit
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("dailyLimit",10001));
        // when
        Response response=request.when().patch("/api/cards/"+pan);
        // then
        error(response,400,"card-management","Daily limit can not be larger than monthly limit");
    }

    @ParameterizedTest @ValueSource(strings={"limit","offset","status","dateFrom","dateTo"})
    void malformedSearchType(String field) {
        // given — binding failure is returned as a field validation error
        var request=given().spec(GATEWAY).queryParam(field,"NOT_A_VALUE");
        // when
        Response response=request.when().get("/api/transactions/search");
        // then — invalid type must identify the rejected field
        error(response,400,"transaction-logger",field);
    }

    @ParameterizedTest @ValueSource(strings={"from","to"})
    void malformedChartDate(String field) {
        // given — ChartsFilter binding failure identifies from/to
        var request=given().spec(GATEWAY).queryParam(field,"NOT_A_DATE");
        // when
        Response response=request.when().get("/api/dashboard/charts");
        // then
        error(response,400,"transaction-logger",field);
    }

    @ParameterizedTest @ValueSource(strings={"pan","stan","terminalId","transmissionDateTime"})
    void feeRequiredField(String field) {
        // given — AcquirerFeeRequest NotBlank/NotNull
        var body=Data.auth(Data.pan()); body.remove(field);
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/simulator/merchant/fee");
        // then
        error(response,400,"Merchant acquirer simulator",field);
    }

    @Test void feeForOwnSimulation() {
        // given — SimulationService stores a fee before dispatch; locate own generated RRN
        activeCard(100000000,10000000,100000000,"ACTIVE");
        Instant started=Instant.now();
        var generated=given().spec(GATEWAY).body(Map.of("count",1,"scenario","grocery","tps",1))
                .when().post("/api/simulator/merchant/run").then().statusCode(200)
                .body("transactions",hasSize(1)).extract().response();
        String stan=generated.path("transactions[0].stan");
        String rrn=generated.path("transactions[0].rrn");

        var own=new ArrayList<Map<String,Object>>();
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).untilAsserted(()-> {
            var response=given().spec(GATEWAY).queryParam("limit",500).when().get("/api/transactions/search");
            response.then().statusCode(200).body("total",greaterThanOrEqualTo(1));
            List<Map<String,Object>> rows=response.jsonPath().getList("transactions");
            var matches=rows.stream().filter(tx->stan.equals(tx.get("stan")))
                    .filter(tx->Instant.parse(tx.get("createdAt").toString()).isAfter(started))
                    .filter(tx->rrn==null || rrn.equals(tx.get("rrn"))).toList();
            org.hamcrest.MatcherAssert.assertThat(matches,hasSize(1));
            own.clear(); own.add(matches.getFirst());
        });
        var tx=own.getFirst();
        var request=given().spec(GATEWAY).body(Map.of("transmissionDateTime",tx.get("transmissionDateTime"),
                "pan",tx.get("pan"),"stan",tx.get("stan"),"amount",tx.get("amount"),"terminalId",tx.get("terminalId")));
        // when
        Response response=request.when().post("/api/simulator/merchant/fee");
        // then
        response.then().statusCode(200).body("acquirerFee",notNullValue());
        org.junit.jupiter.api.Assertions.assertEquals(0,new java.math.BigDecimal(tx.get("acquiringFee").toString())
                .compareTo(response.jsonPath().getObject("acquirerFee",java.math.BigDecimal.class)));
    }

    @Test void merchantWithoutMatchingMcc() {
        // given — SimulationService 404 if no merchants with selected MCC
        var request=given().spec(GATEWAY).body(Map.of("count",1,"scenario","grocery","mccCodes",List.of("9999")));
        // when
        Response response=request.when().post("/api/simulator/merchant/run");
        // then
        error(response,404,"Merchant acquirer simulator","");
        response.then().body("error",equalTo("Resource not found"));
    }

    @ParameterizedTest @ValueSource(strings={"tps","transactionType"})
    void continuousValidation(String field) {
        // given — TerminalStartContinuousRequest
        var body=new LinkedHashMap<String,Object>(Map.of("tps",1,"transactionType","NORMAL"));
        body.put(field,field.equals("tps")?0:null);
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/simulator/terminal/start-continuous");
        // then
        error(response,400,"terminal-simulator",field);
    }
}
