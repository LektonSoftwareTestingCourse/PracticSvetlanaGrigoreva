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

class AdditionalContractsTest {
    @ParameterizedTest @ValueSource(strings={"patch","delete","reserve","rollback"})
    void missingCardOperations(String operation) {
        // given — CardController + CardNotFoundException; API establishes absence
        String pan=Data.pan(); error(given().spec(CARDS).when().get("/api/cards/"+pan),404,"card-management","was not found");
        var request=given().spec(GATEWAY).body(Map.of("pan",pan,"status","ACTIVE","amount",1,"rrn",Data.rrn()));
        // when
        Response response=switch(operation) {
            case "patch" -> request.when().patch("/api/cards/"+pan);
            case "delete" -> request.when().delete("/api/cards/"+pan);
            default -> request.when().post("/api/cards/"+pan+"/"+operation);
        };
        // then
        error(response,404,"card-management","was not found");
    }

    @ParameterizedTest @ValueSource(strings={"dailyLimit","monthlyLimit"})
    void negativePatchLimit(String field) {
        // given — PatchCardRequest @NotNegative, independent of create validation
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of(field,-1));
        // when
        Response response=request.when().patch("/api/cards/"+pan);
        // then
        error(response,400,"card-management","");
        response.then().body("error",equalTo("MethodArgumentNotValidException"));
    }

    @ParameterizedTest @ValueSource(strings={"reserve","rollback"})
    void invalidRrn(String operation) {
        // given — shared @Rrn validation, one format violation
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("pan",pan,"amount",1,"rrn","A".repeat(12)));
        // when
        Response response=request.when().post("/api/cards/"+pan+"/"+operation);
        // then
        error(response,400,"card-management","");
        response.then().body("error",equalTo("MethodArgumentNotValidException"));
    }

    @Test void emptyBins() {
        // given — GenerateCardsRequest @NotEmpty
        var request=given().spec(GATEWAY).body(Map.of("count",1,"bins",List.of()));
        // when
        Response response=request.when().post("/api/cards/generate");
        // then
        error(response,400,"card-management","must not be empty");
    }

    @Test void missingBinOnCreate() {
        // given — no registered BIN: create through API, no direct DB writes
        String bin="9"+Data.stan().substring(1);
        error(given().spec(CARDS).when().get("/api/bins/"+bin),404,"card-management","");
        var body=Data.card(); body.put("bin",bin);
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/cards");
        // then
        error(response,404,"card-management","");
        response.then().body("error",equalTo("BinNotFoundException"));
    }

    @ParameterizedTest @CsvSource({"terminal,terminal-simulator", "merchant,Merchant acquirer simulator"})
    void invalidScenario(String domain,String service) {
        // given — enum deserialization failure
        var request=given().spec(GATEWAY).body(Map.of("count",1,"scenario","UNKNOWN","tps",1));
        // when
        Response response=request.when().post("/api/simulator/"+domain+"/run");
        // then
        error(response,400,service,"UNKNOWN");
    }

    @ParameterizedTest @CsvSource({"terminal,terminal-simulator", "merchant,Merchant acquirer simulator"})
    void invalidTps(String domain,String service) {
        // given — @Min(1), count and scenario valid
        var request=given().spec(GATEWAY).body(Map.of("count",1,"scenario",domain.equals("terminal")?"normal":"grocery","tps",0));
        // when
        Response response=request.when().post("/api/simulator/"+domain+"/run");
        // then
        error(response,400,service,"tps");
    }

    @Test void ignoredCreatedAtOnReplay() {
        // given — TransactionMapper.matches intentionally excludes createdAt
        var tx=Data.transaction(); stored(tx);
        var changed=new LinkedHashMap<>(tx); changed.put("createdAt","2020-01-01T00:00:00Z");
        var request=given().spec(LOGGER).body(changed);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        response.then().statusCode(200).body("id",equalTo(tx.get("id")))
                .body("createdAt",not(equalTo(changed.get("createdAt"))));
    }

    @Test void optionalFieldsNullOnLog() {
        // given — TransactionRequest optional fields accept null (not required)
        var tx=Data.transaction();
        for(String f:List.of("rrn","terminalType","issuerId","acquiringFee","declineReason","authCode","processingTimeMs")) tx.put(f,null);
        var request=given().spec(LOGGER).body(tx);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        response.then().statusCode(201).body("id",equalTo(tx.get("id"))).body("status",equalTo("stored"));
        given().spec(GATEWAY).queryParam("pan",tx.get("pan")).when().get("/api/transactions/search").then().statusCode(200)
                .body("transactions",hasSize(1)).body("transactions[0].authCode",nullValue())
                .body("transactions[0]",hasKey("authCode"));
    }

    static Stream<Arguments> acceptedLengths() {
        return Map.of("mti",4,"terminalId",8,"terminalType",10,"merchantId",15,"acquirerId",10,
                "issuerId",10,"rrn",12,"authCode",6,"declineReason",100).entrySet().stream()
                .flatMap(e->Stream.of(Arguments.of(e.getKey(),1),Arguments.of(e.getKey(),e.getValue())));
    }
    @ParameterizedTest @MethodSource("acceptedLengths")
    void loggerStringBoundaries(String field,int length) {
        // given — @Size(max) allows 1 and max, not exact length; format-specific fields excluded
        var tx=Data.transaction(); tx.put(field,"A".repeat(length));
        var request=given().spec(LOGGER).body(tx);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        response.then().statusCode(201).body("id",equalTo(tx.get("id"))).body("status",equalTo("stored"));
    }
}
