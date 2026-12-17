package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class BinsTest {
    @Test void internalBinLifecycle() {
        // given — BinIssuerController (internal dependency of card creation, no Gateway route)
        String bin="%06d".formatted(500000+new Random().nextInt(400000));
        error(given().spec(CARDS).when().get("/api/bins/"+bin),404,"card-management","");
        var body=Map.of("bin",bin,"issuerId","APIISS");
        var request=given().spec(CARDS).body(body);
        // when
        Response response=request.when().post("/api/bins");
        // then
        response.then().statusCode(201).body("bin",equalTo(bin)).body("issuerId",equalTo("APIISS"));
        try {
            given().spec(CARDS).when().get("/api/bins/"+bin).then().statusCode(200).body("issuerId",equalTo("APIISS"));
            given().spec(CARDS).when().get("/api/bins").then().statusCode(200)
                    .body("findAll { it.bin == '"+bin+"' }",hasSize(1));
            error(given().spec(CARDS).body(body).when().post("/api/bins"),409,"card-management","");
        } finally {
            given().spec(CARDS).when().delete("/api/bins/"+bin).then().statusCode(204).body(equalTo(""));
        }
        error(given().spec(CARDS).when().delete("/api/bins/"+bin),404,"card-management","");
    }
}
