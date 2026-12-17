package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class InternalValidationTest {
    static Stream<Arguments> invalidAuth() {
        List<Arguments> cases=new ArrayList<>();
        for(String field:List.of("mti","stan","pan","processingCode","currencyCode","terminalId","merchantId","mcc","acquirerId","issuerId")) {
            cases.add(Arguments.of(field,null)); cases.add(Arguments.of(field,""));
        }
        for(var e:Map.of("mti",4,"stan",6,"pan",16,"processingCode",6,"currencyCode",3,"terminalId",8,"merchantId",15,"mcc",4).entrySet()) {
            cases.add(Arguments.of(e.getKey(),"1".repeat(e.getValue()-1)));
            cases.add(Arguments.of(e.getKey(),"1".repeat(e.getValue()+1)));
        }
        cases.add(Arguments.of("amount",null)); cases.add(Arguments.of("amount",-1));
        cases.add(Arguments.of("transmissionDateTime",null));
        return cases.stream();
    }

    @ParameterizedTest @MethodSource("invalidAuth")
    void authorizationBeanValidation(String field,Object value) {
        // given — AuthorizationRequest constraints; AuthControllerImpl @Valid
        var body=Data.auth(Data.pan()); body.put(field,value);
        var request=given().spec(AUTH).body(body);
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then — Spring default error; missing field diagnostics tracked in report
        response.then().statusCode(400).body("status",equalTo(400)).body("error",equalTo("Bad Request"))
                .body("path",equalTo("/api/internal/authorize")).body("timestamp",notNullValue());
    }

    @ParameterizedTest @CsvSource({"rrn,123", "rrn,ABCDEFGHIJKL", "pan,123", "pan,ABCDEFGHIJKLMNOP", "amount,0", "amount,-1"})
    void rollbackBeanValidation(String field,String value) {
        // given — RollbackRequest @Rrn/@Pan/@Positive
        var body=new LinkedHashMap<String,Object>(Map.of("pan",Data.pan(),"rrn",Data.rrn(),"amount",100));
        body.put(field,field.equals("amount")?Integer.parseInt(value):value);
        var request=given().spec(AUTH).body(body);
        // when
        Response response=request.when().post("/api/internal/rollback");
        // then
        response.then().statusCode(400).body("status",equalTo(400)).body("error",equalTo("Bad Request"))
                .body("path",equalTo("/api/internal/rollback"));
    }
}
