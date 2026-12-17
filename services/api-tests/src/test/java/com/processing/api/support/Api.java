package com.processing.api.support;

import io.restassured.builder.RequestSpecBuilder;
import io.restassured.filter.log.LogDetail;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import io.restassured.response.Response;
import java.time.Duration;
import java.util.Map;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.awaitility.Awaitility.await;

/** Shared URLs/headers; direct CMS reads avoid Gateway's documented card cache. */
public class Api {
    public static final RequestSpecification GATEWAY = spec("gateway", 8080);
    public static final RequestSpecification CARDS = spec("cards", 8081);
    public static final RequestSpecification SWITCH = spec("switch", 8082);
    public static final RequestSpecification AUTH = spec("auth", 8083);
    public static final RequestSpecification MERCHANT = spec("merchant", 8084);
    public static final RequestSpecification LOGGER = spec("logger", 8088);

    public static final RequestSpecification TERMINAL = spec("terminal", 8085);
    public static final RequestSpecification BIN = spec("bin", 8096);

    public static RequestSpecification rateGateway() {
        return spec("rate",18094);
    }

    private static RequestSpecification spec(String name, int port) {
        return new RequestSpecBuilder().setBaseUri(System.getProperty("api."+name, "http://localhost:"+port))
                .setContentType(ContentType.JSON).setAccept(ContentType.JSON)
                .log(LogDetail.METHOD).log(LogDetail.URI).build();
    }

    public static Response createCard() {
        return given().spec(GATEWAY).body(Data.card()).when().post("/api/cards")
                .then().statusCode(201).body("pan", matchesPattern("[0-9]{16}"))
                .body("id", matchesPattern(Data.UUID_PATTERN)).extract().response();
    }

    public static String activeCard(int balance, int daily, int monthly, String status) {
        String pan = createCard().path("pan");
        given().spec(GATEWAY).body(Map.of("availableBalance", balance, "dailyLimit", daily,
                "monthlyLimit", monthly, "status", status)).when().patch("/api/cards/"+pan)
                .then().statusCode(200).body("pan", equalTo(pan)).body("status", equalTo(status))
                .body("availableBalance", equalTo(balance));
        return pan;
    }

    public static Response store(Map<String,Object> tx) {
        return given().spec(LOGGER).body(tx).when().post("/api/internal/log");
    }

    public static void stored(Map<String,Object> tx) {
        store(tx).then().statusCode(201).body("id", equalTo(tx.get("id"))).body("status", equalTo("stored"));
    }

    public static void error(Response response, int status, String service, String message) {
        response.then().statusCode(status).contentType(ContentType.JSON)
                .body("serviceName", equalTo(service)).body("error", not(emptyOrNullString()))
                .body("message", containsString(message)).body("timestamp", notNullValue());
    }

    /** Queue delivery budget: 10s; HTTP polling 200ms, no fixed sleeps. */
    public static void appears(String pan, String stan) {
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).untilAsserted(() ->
            given().spec(GATEWAY).queryParam("pan", pan).when().get("/api/transactions/search")
                .then().statusCode(200)
                .body("transactions.findAll { it.stan == '"+stan+"' }", hasSize(1)));
    }
}
