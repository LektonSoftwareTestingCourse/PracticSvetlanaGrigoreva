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

class LoggerTest {
    @Test void idempotentDelivery() {
        // given — InternalTransactionController + TransactionService.store
        var tx=Data.transaction(); stored(tx);
        var request=given().spec(LOGGER).body(tx);
        // when
        Response replay=request.when().post("/api/internal/log");
        // then — status AND original data AND exactly one stored row, mutation-sensitive
        replay.then().statusCode(200).body("id",equalTo(tx.get("id")))
                .body("amount",equalTo(tx.get("amount"))).body("pan",equalTo(tx.get("pan")))
                .body("status",equalTo("APPROVED"));
        given().spec(GATEWAY).queryParam("pan",tx.get("pan")).when().get("/api/transactions/search")
                .then().statusCode(200).body("total",equalTo(1)).body("transactions",hasSize(1))
                .body("transactions[0].id",equalTo(tx.get("id")));
    }

    @ParameterizedTest @ValueSource(strings={"amount","stan","pan","status","merchantId","rrn","authCode"})
    void conflictingDelivery(String changed) {
        // given — TransactionMapper.matches, one valid changed field, same id
        var tx=Data.transaction(); stored(tx);
        var altered=new LinkedHashMap<>(tx);
        altered.put(changed,switch(changed) {
            case "amount" -> 101; case "stan" -> Data.stan(); case "pan" -> Data.pan();
            case "status" -> "DECLINED"; case "merchantId" -> Data.merchant();
            case "rrn" -> Data.rrn(); default -> "CD5678";
        });
        var request=given().spec(LOGGER).body(altered);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        error(response,409,"transaction-logger",(String)tx.get("id"));
        response.then().body("error",equalTo("Transaction conflict"));
        given().spec(GATEWAY).queryParam("pan",tx.get("pan")).when().get("/api/transactions/search")
                .then().statusCode(200).body("transactions",hasSize(1))
                .body("transactions[0].amount",equalTo(100)).body("transactions[0].stan",equalTo(tx.get("stan")));
    }

    static Stream<Arguments> invalidTransactions() {
        List<Arguments> cases=new ArrayList<>();
        for(String field:List.of("id","amount","status","transmissionDateTime","createdAt"))
            cases.add(Arguments.of(field,null,"must not be null"));
        for(String field:List.of("mti","stan","pan","processingCode","currencyCode","terminalId","merchantId","mcc","acquirerId")) {
            cases.add(Arguments.of(field,null,"must not be blank"));
            cases.add(Arguments.of(field,"","must not be blank"));
        }
        for(var entry:Map.of("mti",4,"terminalId",8,"terminalType",10,"merchantId",15,"acquirerId",10,
                "issuerId",10,"rrn",12,"authCode",6,"declineReason",100).entrySet())
            cases.add(Arguments.of(entry.getKey(),"A".repeat(entry.getValue()+1),"size must be between"));
        for(var entry:Map.of("stan",6,"processingCode",6,"currencyCode",3,"mcc",4).entrySet()) {
            int n=entry.getValue(); String f=entry.getKey();
            for(String value:List.of("1".repeat(n-1),"1".repeat(n+1),"A".repeat(n)))
                cases.add(Arguments.of(f,value,"exactly "+n+" digits"));
        }
        for(String value:List.of("1".repeat(15),"1".repeat(17),"A".repeat(16)))
            cases.add(Arguments.of("pan",value,"16 digits"));
        for(int value:List.of(0,-1)) cases.add(Arguments.of("amount",value,"must be greater than 0"));
        cases.add(Arguments.of("acquiringFee",-1,"must be greater than or equal to 0"));
        cases.add(Arguments.of("processingTimeMs",-1,"must be greater than or equal to 0"));
        return cases.stream();
    }

    @ParameterizedTest(name="{0}={1}") @MethodSource("invalidTransactions")
    void invalidTransaction(String field,Object value,String rule) {
        // given — TransactionRequest Jakarta validation annotations
        var tx=Data.transaction(); tx.put(field,value);
        var request=given().spec(LOGGER).body(tx);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        error(response,400,"transaction-logger",field+": ");
        response.then().body("message",containsString(rule)).body("error",equalTo("Validation error"))
                .body("retryAfterMs",equalTo("0"));
    }

    @ParameterizedTest @ValueSource(strings={"{","[]","null"})
    void malformedTransaction(String body) {
        // given — logger GlobalExceptionHandler.handleMalformedJson
        var request=given().spec(LOGGER).body(body);
        // when
        Response response=request.when().post("/api/internal/log");
        // then
        error(response,400,"transaction-logger","malformed");
    }
}
