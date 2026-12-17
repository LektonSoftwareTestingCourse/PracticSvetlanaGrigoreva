package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class CardFiltersTest {
    static IntStream combinations() { return IntStream.range(0,16); }

    @ParameterizedTest @MethodSource("combinations")
    void pairwiseCardFilters(int row) {
        // given — CardController.getCards; independent issuer anchors the three own cards
        // binary orthogonal array: parity(row & j), j=1..6, all pairs covered
        String bin="%06d".formatted(600000+new Random().nextInt(300000));
        String issuer="T"+UUID.randomUUID().toString().replace("-","").substring(0,9).toUpperCase(Locale.ROOT);
        error(given().spec(CARDS).when().get("/api/bins/"+bin),404,"card-management","");
        given().spec(CARDS).body(Map.of("bin",bin,"issuerId",issuer)).when().post("/api/bins")
                .then().statusCode(201).body("issuerId",equalTo(issuer));
        List<String> pans=new ArrayList<>();
        try {
            for(int i=0;i<3;i++) {
                var body=Data.card(); body.put("bin",bin);
                pans.add(given().spec(GATEWAY).body(body).when().post("/api/cards").then().statusCode(201)
                        .body("status",equalTo("ACTIVE")).body("issuerId",equalTo(issuer)).extract().path("pan"));
            }
            var params=new LinkedHashMap<String,Object>(); params.put("issuerId",issuer);
            String[] fields={"bin","status","startDate","endDate"};
            Object[] values={bin,"ACTIVE","2000-01-01T00:00:00Z","2099-01-01T00:00:00Z"};
            for(int i=0;i<4;i++) if(Integer.bitCount(row & (i+1))%2==1) params.put(fields[i],values[i]);
            int limit=Integer.bitCount(row & 5)%2==0?1:10000;
            int offset=Integer.bitCount(row & 6)%2;
            params.put("limit",limit); params.put("offset",offset);
            var request=given().spec(GATEWAY).queryParams(params);
            // when
            Response response=request.when().get("/api/cards");
            // then
            response.then().statusCode(200).body("total",equalTo(3))
                    .body("cards",hasSize(Math.min(limit,3-offset)))
                    .body("cards.issuerId",everyItem(equalTo(issuer)))
                    .body("cards.pan",everyItem(isIn(pans)));
            given().spec(GATEWAY).queryParams("bin",bin,"offset",3).when().get("/api/cards")
                    .then().statusCode(200).body("total",equalTo(3)).body("cards",hasSize(0));
        } finally {
            for(String pan:pans) given().spec(GATEWAY).when().delete("/api/cards/"+pan).then().statusCode(204).body(equalTo(""));
            given().spec(CARDS).when().delete("/api/bins/"+bin).then().statusCode(204).body(equalTo(""));
        }
    }
}
