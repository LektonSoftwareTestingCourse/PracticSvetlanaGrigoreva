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

class AuthorizationTest {
    @ParameterizedTest @CsvSource({"BLOCKED,05,CARD_BLOCKED,403", "INACTIVE,05,CARD_INACTIVE,403",
            "EXPIRED,54,CARD_EXPIRED,403", "ACTIVE,51,INSUFFICIENT_FUNDS,422",
            "ACTIVE,61,EXCEEDS_AMOUNT_LIMIT,400"})
    void businessDeclines(String state, String code, String reason, int http) {
        // given — AuthServiceImpl.authorize + DeclineOutcome + AuthControllerImpl
        int balance = reason.equals("INSUFFICIENT_FUNDS") ? 99 : 10000;
        int daily = reason.equals("EXCEEDS_AMOUNT_LIMIT") ? 99 : 10000;
        String pan = activeCard(balance, daily, 100000, state);
        var request = given().spec(AUTH).body(Data.auth(pan));
        // when
        Response response = request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(http).body("status", equalTo("DECLINED"))
                .body("responseCode", equalTo(code)).body("declineReason", equalTo(reason))
                .body("authCode", nullValue()).body("rrn", nullValue());
        given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200)
                .body("availableBalance", equalTo(balance));
    }

    @Test void expiredByRequestDate() {
        // given — AuthServiceImpl expiry branch, distinct from EXPIRED card state
        var card = createCard(); String pan = card.path("pan");
        String expiry = card.path("expiryDate");
        YearMonth ym = expiry.matches("[0-9]{4}-[0-9]{2}") ? YearMonth.parse(expiry)
                : YearMonth.of(2000+Integer.parseInt(expiry.substring(2)), Integer.parseInt(expiry.substring(0,2)));
        var body = Data.auth(pan); body.put("transmissionDateTime", ym.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString());
        var request = given().spec(AUTH).body(body);
        // when
        Response response = request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(403).body("responseCode", equalTo("54"))
                .body("declineReason", equalTo("CARD_EXPIRED")).body("status", equalTo("DECLINED"));
    }

    @Test void missingCard() {
        // given — random PAN confirmed absent via API before the request
        String pan = Data.pan();
        error(given().spec(CARDS).when().get("/api/cards/"+pan),404,"card-management","was not found");
        var request = given().spec(AUTH).body(Data.auth(pan));
        // when
        Response response = request.when().post("/api/internal/authorize");
        // then — DeclineOutcome.CARD_NOT_FOUND
        response.then().statusCode(404).body("responseCode", equalTo("14"))
                .body("declineReason", equalTo("CARD_NOT_FOUND"));
    }

    @ParameterizedTest @ValueSource(ints={1, 100})
    void balanceAndLimitInclusiveBoundary(int amount) {
        // given — compareTo > 0 rejects; equality to balance/daily/monthly allowed
        String pan = activeCard(amount, amount, amount, "ACTIVE");
        var body = Data.auth(pan); body.put("amount", amount);
        var request = given().spec(AUTH).body(body);
        // when
        Response response = request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(200).body("responseCode", equalTo("00"))
                .body("status", equalTo("APPROVED")).body("authCode", matchesPattern("[A-Z0-9]{6}"));
    }

    @Test void monthlyCumulativeLimit() {
        // given — LimitUsageRepository: different days, same month
        String pan = activeCard(10000, 100, 150, "ACTIVE");
        var first = Data.auth(pan); var second = Data.auth(pan);
        LocalDate day = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        first.put("transmissionDateTime", day.atStartOfDay().toInstant(ZoneOffset.UTC).toString());
        second.put("transmissionDateTime", day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString());
        given().spec(AUTH).body(first).when().post("/api/internal/authorize").then().statusCode(200).body("responseCode", equalTo("00"));
        var request = given().spec(AUTH).body(second);
        // when
        Response response = request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(400).body("responseCode", equalTo("61"))
                .body("declineReason", equalTo("EXCEEDS_AMOUNT_LIMIT"));
    }

    @Test void rollbackAndNoDelayedDebit() {
        // given — CMS reserve/rollback contracts; observe for 2s after successful rollback
        String pan = activeCard(1000, 1000, 10000, "ACTIVE");
        var approved = given().spec(AUTH).body(Data.auth(pan)).when().post("/api/internal/authorize")
                .then().statusCode(200).body("status", equalTo("APPROVED")).extract().response();
        var body = Map.of("pan", pan, "rrn", approved.path("rrn"), "amount", 100);
        var request = given().spec(AUTH).body(body);
        // when
        Response response = request.when().post("/api/internal/rollback");
        // then
        response.then().statusCode(200).body("responseCode", equalTo("00"));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(4)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200)
                        .body("availableBalance", equalTo(1000)));
        given().spec(AUTH).body(body).when().post("/api/internal/rollback").then().statusCode(409)
                .body("responseCode", equalTo("05")).body("declineReason", equalTo("ALREADY_ROLLED_BACK"));
    }

    @Test void rollbackMissingReservation() {
        // given — AuthControllerImpl.rollback maps TRANSACTION_NOT_FOUND to 404
        String pan = activeCard(1000,1000,10000,"ACTIVE");
        var request = given().spec(AUTH).body(Map.of("pan",pan,"rrn",Data.rrn(),"amount",100));
        // when
        Response response = request.when().post("/api/internal/rollback");
        // then
        response.then().statusCode(404).body("declineReason",equalTo("TRANSACTION_NOT_FOUND"))
                .body("responseCode",equalTo("14"));
    }
}
