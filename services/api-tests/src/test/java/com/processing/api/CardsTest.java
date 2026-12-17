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

class CardsTest {
    @Test void createReadPatchAndCache() {
        // given — api-spec §2; CardController; ResponseCachingGatewayFilterFactory
        var body = Data.card();
        var request = given().spec(GATEWAY).body(body);
        // when
        Response created = request.when().post("/api/cards");
        // then
        created.then().statusCode(201).body("id", matchesPattern(Data.UUID_PATTERN))
                .body("pan", matchesPattern("400000[0-9]{10}"))
                .body("cardholderName", equalTo(body.get("cardholderName")))
                .body("currencyCode", equalTo("643")).body("dailyLimit", equalTo(100000))
                .body("monthlyLimit", equalTo(1000000)).body("availableBalance", equalTo(1000000))
                .body("createdAt", notNullValue()).body("issuerId", notNullValue());
        String pan = created.path("pan");
        given().spec(GATEWAY).when().get("/api/cards/"+pan).then().statusCode(200)
                .header("X-Cache", equalTo("MISS")).body("pan", equalTo(pan));
        given().spec(GATEWAY).when().get("/api/cards/"+pan).then().statusCode(200)
                .header("X-Cache", equalTo("HIT")).body("pan", equalTo(pan));
        given().spec(GATEWAY).body(Map.of("status","BLOCKED")).when().patch("/api/cards/"+pan)
                .then().statusCode(200).body("status",equalTo("BLOCKED"));
        given().spec(GATEWAY).when().get("/api/cards/"+pan).then().statusCode(200)
                .body("status", equalTo("BLOCKED")).header("X-Cache", equalTo("MISS"));
    }

    static Stream<Arguments> invalidCreate() {
        List<Arguments> cases = new ArrayList<>();
        for (String field : List.of("bin","cardholderName","currencyCode")) {
            cases.add(Arguments.of(field, null)); cases.add(Arguments.of(field,""));
        }
        for (String v : List.of("40000","4000000","ABCDEF")) cases.add(Arguments.of("bin",v));
        for (String v : List.of("64","6430","ABC")) cases.add(Arguments.of("currencyCode",v));
        for (String v : List.of("ivan","ИВАН","IVAN1")) cases.add(Arguments.of("cardholderName",v));
        cases.add(Arguments.of("dailyLimit",-1)); cases.add(Arguments.of("monthlyLimit",-1));
        return cases.stream();
    }

    @ParameterizedTest @MethodSource("invalidCreate")
    void invalidCard(String field,Object value) {
        // given — CreateCardRequest annotations; CMS currently omits field name (report D03)
        var body=Data.card(); body.put(field,value);
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/cards");
        // then
        error(response,400,"card-management","");
        response.then().body("message",not(emptyOrNullString())).body("error",equalTo("MethodArgumentNotValidException"));
    }

    @ParameterizedTest @ValueSource(strings={"1","400000000000000","40000000000000000","ABCDEFGHIJKLMNOP"})
    void invalidPan(String pan) {
        // given — @Pan on CardController path variable
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().get("/api/cards/"+pan);
        // then
        error(response,400,"card-management","16 digits");
    }

    @ParameterizedTest @ValueSource(ints={1,2})
    void generate(int count) {
        // given — GenerateCardsRequest / CardGeneratorController
        var request=given().spec(GATEWAY).body(Map.of("count",count,"bins",List.of("400000")));
        // when
        Response response=request.when().post("/api/cards/generate");
        // then
        response.then().statusCode(201).body("generated",equalTo(count)).body("cards",hasSize(count))
                .body("cards.pan",everyItem(matchesPattern("[0-9]{16}")));
    }

    @ParameterizedTest @ValueSource(ints={0,-1})
    void invalidGenerateCount(int count) {
        // given — @Min(1)
        var request=given().spec(GATEWAY).body(Map.of("count",count,"bins",List.of("400000")));
        // when
        Response response=request.when().post("/api/cards/generate");
        // then
        error(response,400,"card-management","greater than or equal to 1");
    }

    @Test void bulkUpdateOnlyOwnPan() {
        // given — BulkUpdateRequest, no global BIN update shared by tests
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(GATEWAY).body(Map.of("pans",List.of(pan),"status","BLOCKED"));
        // when
        Response response=request.when().post("/api/cards/bulk-update");
        // then
        response.then().statusCode(200).body("updated",equalTo(1));
        given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200).body("status",equalTo("BLOCKED"));
    }

    @Test void bulkUpdateRejectsTwoSelectors() {
        // given — CardServiceImpl.bulkUpdateStatus: selectors mutually exclusive
        var request=given().spec(GATEWAY).body(Map.of("pans",List.of(Data.pan()),"bins",List.of("400000"),"status","BLOCKED"));
        // when
        Response response=request.when().post("/api/cards/bulk-update");
        // then
        error(response,400,"card-management","Only one");
    }

    @Test void deleteTwice() {
        // given — CardEntity @SQLRestriction hides DELETED rows; repeated delete returns 404
        String pan=createCard().path("pan");
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().delete("/api/cards/"+pan);
        // then
        response.then().statusCode(204).body(equalTo(""));
        error(given().spec(CARDS).when().get("/api/cards/"+pan),404,"card-management","was not found");
        error(given().spec(GATEWAY).when().delete("/api/cards/"+pan),404,"card-management","was not found");
    }

    @ParameterizedTest @CsvSource({"limit,0,400", "limit,-1,400", "limit,10001,413", "offset,-1,400", "bin,123,400", "issuerId,lowercase,400"})
    void invalidListParameters(String field,String value,int status) {
        // given — CardController.getCards validation; max page limit 10000
        var request=given().spec(GATEWAY).queryParam(field,value);
        // when
        Response response=request.when().get("/api/cards");
        // then
        error(response,status,"card-management","");
        response.then().body("message",not(emptyOrNullString()));
    }

    @Test void listWithAllFilters() {
        // given — CardController query parameters; filtering anchored to generated card
        String pan=activeCard(1000,1000,10000,"ACTIVE");
        var card=given().spec(CARDS).when().get("/api/cards/"+pan).then().statusCode(200).body("pan",equalTo(pan)).extract().response();
        var request=given().spec(GATEWAY).queryParams(Map.of("bin","400000","status","ACTIVE","issuerId",card.path("issuerId"),
                "startDate","2000-01-01T00:00:00Z","endDate","2099-01-01T00:00:00Z","limit",10000,"offset",0));
        // when
        Response response=request.when().get("/api/cards");
        // then
        response.then().statusCode(200).body("total",greaterThanOrEqualTo(1))
                .body("cards.findAll { it.pan == '"+pan+"' }",hasSize(1));
    }
}
