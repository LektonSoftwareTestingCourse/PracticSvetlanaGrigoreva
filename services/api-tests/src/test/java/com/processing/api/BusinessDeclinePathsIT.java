package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.StatusFixtures.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** AuthServiceImpl catch/retry paths; real service and controller, only its dependency fails. */
@EnabledIfSystemProperty(named="api.statusFixtures",matches="true")
class BusinessDeclinePathsIT {
    @AfterEach void restoreDependencies() {reset();}

    private String ownCard() {return Api.activeCard(1000,1000,10000,"ACTIVE");}
    private Map<String,Object> payload(String method,String pan) {
        return method.equals("rollback")?Map.of("pan",pan,"rrn",Data.rrn(),"amount",100):Data.auth(pan);
    }
    private String endpoint(String method) {return method.equals("rollback")?"/api/internal/rollback":"/api/internal/authorize";}
    private void declined(Response response,int http,String code,String reason,String pan) {
        declined(response,http,code,reason,pan,null);
    }
    private void declined(Response response,int http,String code,String reason,String pan,String rrn) {
        response.then().statusCode(http).body("status",equalTo("DECLINED"))
                .body("responseCode",equalTo(code)).body("declineReason",equalTo(reason))
                .body("rrn",equalTo(rrn)).body("authCode",nullValue());
        given().spec(Api.CARDS).when().get("/api/cards/"+pan).then().statusCode(200)
                .body("availableBalance",equalTo(1000));
    }

    @ParameterizedTest @ValueSource(strings={"duplicate-key","constraint-violation"})
    void unavailableDatabaseAfterRetry(String initialFailure) {
        // given - AuthServiceImpl.authorize retries after either collision exception, then catches failure
        String pan=ownCard();
        sequence("authorization","limitUsageRepository","upsertLimitUsage",initialFailure,"data-access");
        var request=given().spec(http("authorization")).body(Data.auth(pan));
        // when - the real service makes its first attempt and one retry
        Response response=request.when().post("/api/internal/authorize");
        // then - an immediate DB failure alone cannot satisfy this test
        declined(response,400,"96","DB_UNAVAILABLE",pan);
        matchedCalls("authorization",2);
        record("authorization","POST","/api/internal/authorize",400,"db-unavailable-after-retry-"+initialFailure);
    }

    @ParameterizedTest @ValueSource(strings={"getCard","reserve","rollback"})
    void unknownReasonAtEachClientOperation(String method) {
        // given - separate generic catch branches in AuthServiceImpl.authorize and rollback
        String pan=ownCard();
        fault("authorization","runtime","cardManagementClientImpl",method);
        var body=payload(method,pan);
        var request=given().spec(http("authorization")).body(body);
        // when - earlier steps remain real, only the chosen client operation fails
        Response response=request.when().post(endpoint(method));
        // then - code 05 must be distinguished from CARD_BLOCKED/INACTIVE/ALREADY_ROLLED_BACK
        declined(response,400,"05","UNKNOWN_REASON",pan,(String)body.get("rrn"));
        matchedCalls("authorization",1);
        record("authorization","POST",endpoint(method),400,"unknown-reason-at-"+method);
    }

    @Test void unknownReasonForDeletedCardState() {
        // given - AuthServiceImpl non-ACTIVE switch default; DELETED is distinct from a null status
        String pan=ownCard();
        Map<String,Object> card=new LinkedHashMap<>(given().spec(Api.CARDS).when().get("/api/cards/"+pan)
                .then().statusCode(200).body("status",equalTo("ACTIVE")).extract().jsonPath().getMap("$"));
        card.put("status","DELETED");
        snapshot("authorization","cardManagementClientImpl","getCard",card);
        var request=given().spec(http("authorization")).body(Data.auth(pan));
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then - the real service evaluates the unsupported card state
        declined(response,400,"05","UNKNOWN_REASON",pan);
        matchedCalls("authorization",1);
        record("authorization","POST","/api/internal/authorize",400,"unknown-reason-deleted-card-state");
    }

    @ParameterizedTest @ValueSource(strings={"getCard","reserve","rollback"})
    void unavailableDependencyAtEachClientOperation(String method) {
        // given - ResourceAccessException is a separate path from HTTP 500/503 already tested via CMS stub
        String pan=ownCard();
        fault("authorization","resource-access","cardManagementClientImpl",method);
        var body=payload(method,pan);
        var request=given().spec(http("authorization")).body(body);
        // when
        Response response=request.when().post(endpoint(method));
        // then - the transport exception is mapped by the real AuthServiceImpl
        declined(response,503,"96","SERVICE_UNAVAILABLE",pan,(String)body.get("rrn"));
        matchedCalls("authorization",1);
        record("authorization","POST",endpoint(method),503,"service-unavailable-transport-at-"+method);
    }

    @Test void accumulatedDailyLimit() {
        // given - checkAndUpdateLimits: cumulative daily usage, distinct from the single-payment and monthly paths
        String pan=Api.activeCard(1000,150,10000,"ACTIVE");
        var first=Data.auth(pan);var second=Data.auth(pan);
        second.put("transmissionDateTime",first.get("transmissionDateTime"));
        given().spec(http("authorization")).body(first).when().post("/api/internal/authorize")
                .then().statusCode(200).body("responseCode",equalTo("00")).body("status",equalTo("APPROVED"));
        var request=given().spec(http("authorization")).body(second);
        // when - each amount is below 150, but 100 + 100 exceeds the same-day limit
        Response response=request.when().post("/api/internal/authorize");
        // then - only the first approval debits the card
        response.then().statusCode(400).body("responseCode",equalTo("61"))
                .body("declineReason",equalTo("EXCEEDS_AMOUNT_LIMIT")).body("status",equalTo("DECLINED"));
        given().spec(Api.CARDS).when().get("/api/cards/"+pan).then().statusCode(200)
                .body("availableBalance",equalTo(900));
        record("authorization","POST","/api/internal/authorize",400,"cumulative-daily-limit");
    }
}
