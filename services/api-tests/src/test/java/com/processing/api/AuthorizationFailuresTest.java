package com.processing.api;

import com.processing.api.support.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** Real Authorization process, controlled HTTP-only CMS dependency; no SQL or AMQP clients. */
@EnabledIfSystemProperty(named="api.authFault", matches=".+")
class AuthorizationFailuresTest {
    static HttpServer cms;
    static final ObjectMapper JSON=new ObjectMapper();
    static volatile Map<String,Object> card;
    static volatile int getStatus, reserveStatus, rollbackStatus;
    static volatile boolean malformed;
    static RequestSpecification faultAuth;

    @BeforeAll static void startDependency() throws Exception {
        faultAuth=new RequestSpecBuilder().setBaseUri(System.getProperty("api.authFault"))
                .setContentType(ContentType.JSON).setAccept(ContentType.JSON).build();
        cms=HttpServer.create(new InetSocketAddress(Integer.getInteger("api.stubPort",19091)),0);
        cms.createContext("/api/cards", exchange -> {
            String path=exchange.getRequestURI().getPath();
            int status=path.endsWith("/reserve")?reserveStatus:path.endsWith("/rollback")?rollbackStatus:getStatus;
            byte[] body=(malformed?"{":JSON.writeValueAsString(card)).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(status,body.length);
            try(var output=exchange.getResponseBody()) { output.write(body); }
        });
        cms.start();
    }

    @AfterAll static void stopDependency() { if(cms!=null) cms.stop(0); }

    @BeforeEach void prepare() {
        card=new LinkedHashMap<>(createCard().jsonPath().getMap("$"));
        card.put("status","ACTIVE"); card.put("availableBalance",10000);
        card.put("dailyLimit",10000); card.put("monthlyLimit",100000);
        getStatus=200; reserveStatus=200; rollbackStatus=200; malformed=false;
    }

    @ParameterizedTest @CsvSource({"400,404,14,CARD_NOT_FOUND", "404,404,14,CARD_NOT_FOUND",
            "402,403,05,CARD_BLOCKED", "500,503,96,SERVICE_UNAVAILABLE",
            "503,503,96,SERVICE_UNAVAILABLE", "418,503,96,SERVICE_UNAVAILABLE"})
    void cardLookupFailures(int dependency,int http,String code,String reason) {
        // given — CardManagementClientImpl.getCard + AuthServiceImpl catch branches
        getStatus=dependency;
        var request=given().spec(faultAuth).body(Data.auth((String)card.get("pan")));
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(http).body("status",equalTo("DECLINED"))
                .body("responseCode",equalTo(code)).body("declineReason",equalTo(reason));
    }

    @ParameterizedTest @CsvSource({"400,404,14,CARD_NOT_FOUND", "404,404,14,CARD_NOT_FOUND",
            "402,422,51,INSUFFICIENT_FUNDS", "500,503,96,SERVICE_UNAVAILABLE",
            "503,503,96,SERVICE_UNAVAILABLE", "409,503,96,RESERVATION_FAILED"})
    void reservationFailures(int dependency,int http,String code,String reason) {
        // given — alternate path: card lookup succeeds, failure happens on reserve HTTP
        reserveStatus=dependency;
        var request=given().spec(faultAuth).body(Data.auth((String)card.get("pan")));
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(http).body("status",equalTo("DECLINED"))
                .body("responseCode",equalTo(code)).body("declineReason",equalTo(reason));
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void unknownReason(boolean invalidJson) {
        // given — malformed downstream JSON vs parsed card with null status, two catch paths
        malformed=invalidJson;
        if(!invalidJson) card.put("status",null);
        var request=given().spec(faultAuth).body(Data.auth((String)card.get("pan")));
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then
        response.then().statusCode(400).body("responseCode",equalTo("05"))
                .body("declineReason",equalTo("UNKNOWN_REASON")).body("status",equalTo("DECLINED"));
    }

    @ParameterizedTest @CsvSource({"400,404,14,TRANSACTION_NOT_FOUND", "404,404,14,TRANSACTION_NOT_FOUND",
            "409,409,05,ALREADY_ROLLED_BACK", "500,503,96,SERVICE_UNAVAILABLE",
            "503,503,96,SERVICE_UNAVAILABLE", "418,503,96,ROLLBACK_FAILED"})
    void rollbackFailures(int dependency,int http,String code,String reason) {
        // given — CardManagementClientImpl.rollback + AuthControllerImpl mapping
        rollbackStatus=dependency;
        var request=given().spec(faultAuth).body(Map.of("pan",card.get("pan"),"rrn",Data.rrn(),"amount",100));
        // when
        Response response=request.when().post("/api/internal/rollback");
        // then
        response.then().statusCode(http).body("responseCode",equalTo(code))
                .body("declineReason",equalTo(reason)).body("status",equalTo("DECLINED"));
    }
}
