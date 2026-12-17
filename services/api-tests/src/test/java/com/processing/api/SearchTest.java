package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.time.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class SearchTest {
    static IntStream pairs() { return IntStream.range(0,16); }

    @ParameterizedTest(name="pairwise row {0}") @MethodSource("pairs")
    void pairwiseFilters(int row) {
        // given — TransactionFilter + TransactionSpecification. Orthogonal binary array:
        // factor j = parity(row & j), j=1..9; any two columns have all four pairs.
        // merchantId is the isolation anchor; its omission is tested separately.
        String merchant=Data.merchant(), pan=Data.pan();
        var tx=Data.transaction(); tx.put("merchantId",merchant); tx.put("pan",pan);
        tx.put("status","DECLINED"); tx.put("declineReason","CARD BLOCKED"); tx.put("authCode",null);
        for(int i=0;i<3;i++) {
            var copy=new LinkedHashMap<>(tx); copy.put("id",UUID.randomUUID().toString());
            copy.put("stan",Data.stan()); copy.put("rrn",Data.rrn()); stored(copy);
        }
        String date=LocalDate.now(ZoneOffset.UTC).toString();
        String[] fields={"pan","status","dateFrom","dateTo","issuerId","mcc","declineReason"};
        Object[] values={pan,"DECLINED",date,date,"ISS001","5411","BLOCKED"};
        var params=new LinkedHashMap<String,Object>(); params.put("merchantId",merchant);
        for(int i=0;i<fields.length;i++) if(Integer.bitCount(row & (i+1))%2==1) params.put(fields[i],values[i]);
        int limit=Integer.bitCount(row & 8)%2==0?1:500;
        int offset=Integer.bitCount(row & 9)%2;
        params.put("limit",limit); params.put("offset",offset);
        var request=given().spec(GATEWAY).queryParams(params);
        // when
        Response response=request.when().get("/api/transactions/search");
        // then
        response.then().statusCode(200).body("total",equalTo(3))
                .body("transactions",hasSize(Math.min(limit,3-offset)))
                .body("transactions.merchantId",everyItem(equalTo(merchant)))
                .body("transactions.pan",everyItem(equalTo(pan)));
    }

    @ParameterizedTest @CsvSource({"pan,9999999999999999", "status,DECLINED", "merchantId,NOMATCH",
            "issuerId,NONE", "mcc,9999", "declineReason,NOMATCH", "dateFrom,2099-01-01", "dateTo,2000-01-01"})
    void unmatchedFilter(String field,String value) {
        // given — each filter independently excludes the created row, PAN isolates lookup
        var tx=Data.transaction(); stored(tx);
        var params=new LinkedHashMap<String,Object>(); params.put("pan",tx.get("pan"));
        params.put("merchantId",tx.get("merchantId")); params.put(field,value);
        var request=given().spec(GATEWAY).queryParams(params);
        // when
        Response response=request.when().get("/api/transactions/search");
        // then
        response.then().statusCode(200).body("total",equalTo(0)).body("transactions",hasSize(0));
    }

    @ParameterizedTest @CsvSource({"limit,0,limit", "limit,-1,limit", "limit,501,limit", "offset,-1,offset"})
    void invalidPagination(String field,String value,String messageField) {
        // given — TransactionFilter @Positive, @Max(500), @PositiveOrZero
        var request=given().spec(GATEWAY).queryParam(field,value);
        // when
        Response response=request.when().get("/api/transactions/search");
        // then
        error(response,400,"transaction-logger",messageField);
        response.then().body("error",equalTo("Validation error"));
    }

    @Test void invertedDateRange() {
        // given — @ValidDateRange (report D04: object error must not lose message)
        var request=given().spec(GATEWAY).queryParams(Map.of("dateFrom","2026-12-02","dateTo","2026-12-01"));
        // when
        Response response=request.when().get("/api/transactions/search");
        // then
        error(response,400,"transaction-logger","");
        response.then().body("error",equalTo("Validation error"));
    }

    @Test void defaultsAndOffsetPastEnd() {
        // given — defaults 50/0; total is independent of offset
        var tx=Data.transaction(); stored(tx);
        var request=given().spec(GATEWAY).queryParam("pan",tx.get("pan"));
        // when
        Response response=request.when().get("/api/transactions/search");
        // then
        response.then().statusCode(200).body("total",equalTo(1)).body("transactions",hasSize(1))
                .body("transactions[0].id",equalTo(tx.get("id")));
        given().spec(GATEWAY).queryParams(Map.of("pan",tx.get("pan"),"offset",1)).when().get("/api/transactions/search")
                .then().statusCode(200).body("total",equalTo(1)).body("transactions",hasSize(0));
    }

    @Test void csvExport() {
        // given — TransactionController.export: limit/offset are ignored by export
        var tx=Data.transaction(); stored(tx);
        var request=given().spec(GATEWAY).accept("text/csv")
                .queryParams(Map.of("pan",tx.get("pan"),"limit",1,"offset",1));
        // when
        Response response=request.when().get("/api/transactions/export");
        // then
        response.then().statusCode(200).contentType("text/csv")
                .header("Content-Disposition",containsString("transactions.csv"))
                .body(containsString((String)tx.get("id"))).body(containsString((String)tx.get("stan")));
    }
}
