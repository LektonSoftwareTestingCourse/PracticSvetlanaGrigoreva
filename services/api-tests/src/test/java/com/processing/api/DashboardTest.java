package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DashboardTest {
    @Test void statsInvariants() {
        // given — api-spec §5; global values are checked as invariants, never fixed totals
        stored(Data.transaction());
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().get("/api/dashboard/stats");
        // then
        response.then().statusCode(200).body("totalTransactions",greaterThanOrEqualTo(1))
                .body("approvedCount",greaterThanOrEqualTo(1)).body("declinedCount",greaterThanOrEqualTo(0))
                .body("approvalRate",allOf(greaterThanOrEqualTo(0f),lessThanOrEqualTo(1f)))
                .body("totalAmount",notNullValue()).body("averageAmount",notNullValue())
                .body("avgProcessingTimeMs",notNullValue()).body("transactionsPerMinute",greaterThanOrEqualTo(0));
        assertEquals(response.jsonPath().getLong("totalTransactions"),
                response.jsonPath().getLong("approvedCount")+response.jsonPath().getLong("declinedCount"));
    }

    @ParameterizedTest @ValueSource(ints={1,20,500})
    void recentBoundary(int limit) {
        // given — DashboardController.getRecent 1..500, createdAt descending
        var request=given().spec(GATEWAY).queryParam("limit",limit);
        // when
        Response response=request.when().get("/api/dashboard/recent");
        // then
        response.then().statusCode(200).body("size()",lessThanOrEqualTo(limit))
                .body("id",everyItem(matchesPattern(Data.UUID_PATTERN)));
    }

    @ParameterizedTest @ValueSource(ints={0,-1,501})
    void invalidRecentLimit(int limit) {
        // given — DashboardController validation
        var request=given().spec(GATEWAY).queryParam("limit",limit);
        // when
        Response response=request.when().get("/api/dashboard/recent");
        // then
        error(response,400,"transaction-logger","limit");
    }

    @ParameterizedTest @ValueSource(strings={"hour","day"})
    void charts(String granularity) {
        // given — ChartsFilter / DashboardController; empty isolated future interval
        var request=given().spec(GATEWAY).queryParams("granularity",granularity,
                "from","2099-01-01T00:00:00Z","to","2099-01-02T00:00:00Z");
        // when
        Response response=request.when().get("/api/dashboard/charts");
        // then
        response.then().statusCode(200).body("$",hasSize(0));
    }

    @Test void invalidChartGranularity() {
        // given — ChartsFilter @Pattern
        var request=given().spec(GATEWAY).queryParam("granularity","week");
        // when
        Response response=request.when().get("/api/dashboard/charts");
        // then
        error(response,400,"transaction-logger","granularity");
    }
}
