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

class ReservationsTest {
    @Test void reserveDuplicateAndRollback() {
        // given — CardController.reserve/rollback and Reservation.startRollback
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var body=Map.of("amount",100,"rrn",Data.rrn());
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/cards/"+pan+"/reserve");
        // then
        response.then().statusCode(200).body("pan",equalTo(pan)).body("availableBalance",equalTo(900));
        error(given().spec(GATEWAY).body(body).when().post("/api/cards/"+pan+"/reserve"),409,"card-management","");
        given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200).body("availableBalance",equalTo(900));
        var rollback=Map.of("amount",100,"rrn",body.get("rrn"),"pan",pan);
        given().spec(GATEWAY).body(rollback).when().post("/api/cards/"+pan+"/rollback")
                .then().statusCode(200).body("availableBalance",equalTo(1000));
        error(given().spec(GATEWAY).body(rollback).when().post("/api/cards/"+pan+"/rollback"),409,"card-management","");
        given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200).body("availableBalance",equalTo(1000));
    }

    @ParameterizedTest @ValueSource(ints={0,-1})
    void invalidAmount(int amount) {
        // given — ReserveRequest @Positive
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("amount",amount,"rrn",Data.rrn()));
        // when
        Response response=request.when().post("/api/cards/"+pan+"/reserve");
        // then
        error(response,400,"card-management","greater than 0");
    }

    @Test void insufficientFunds() {
        // given — Card.startReservation balance check
        String pan=activeCard(99,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("amount",100,"rrn",Data.rrn()));
        // when
        Response response=request.when().post("/api/cards/"+pan+"/reserve");
        // then
        error(response,402,"card-management","");
        response.then().body("error",equalTo("InsufficientFundsException"));
    }

    @Test void blockedReservation() {
        // given — Card.checkStatusOrThrow
        String pan=activeCard(1000,1000,10000,"BLOCKED");
        var request=given().spec(GATEWAY).body(Map.of("amount",100,"rrn",Data.rrn()));
        // when
        Response response=request.when().post("/api/cards/"+pan+"/reserve");
        // then
        error(response,409,"card-management","BLOCKED");
    }

    @Test void missingReservation() {
        // given — ReservationNotFoundException
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("pan",pan,"amount",100,"rrn",Data.rrn()));
        // when
        Response response=request.when().post("/api/cards/"+pan+"/rollback");
        // then
        error(response,404,"card-management","");
        response.then().body("error",equalTo("ReservationNotFoundException"));
    }
}
