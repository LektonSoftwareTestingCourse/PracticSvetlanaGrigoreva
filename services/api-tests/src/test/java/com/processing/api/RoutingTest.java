package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class RoutingTest {
    @Test void internalRoute() {
        // given — RouteController / RouteService; direct HTTP entry participates in chain
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var body=Data.auth(pan); var request=given().spec(SWITCH).body(body);
        // when
        Response response=request.when().post("/api/internal/route");
        // then
        response.then().statusCode(200).body("status",equalTo("APPROVED"))
                .body("responseCode",equalTo("00")).body("rrn",matchesPattern("[0-9]{12}"));
        appears(pan,(String)body.get("stan"));
    }

    @ParameterizedTest @ValueSource(strings={"BLOCKED","INACTIVE","EXPIRED"})
    void gatewayPreservesBusinessDecline(String state) {
        // given — Switch AuthorizationClient preserves 4xx body; public contract 200
        String pan=activeCard(1000,1000,10000,state);
        var request=given().spec(GATEWAY).body(Data.auth(pan));
        // when
        Response response=request.when().post("/api/transactions");
        // then
        response.then().statusCode(200).body("status",equalTo("DECLINED"))
                .body("responseCode",equalTo(state.equals("EXPIRED")?"54":"05"))
                .body("declineReason",equalTo("CARD_"+state)).body("authCode",nullValue());
    }
}
