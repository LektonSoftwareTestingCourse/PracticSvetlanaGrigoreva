package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class ContinuousSimulatorTest {
    @Test void continuousLifecycle() {
        // given — TerminalSimulatorController.startContinuous/stop; always stop in finally
        activeCard(1000000,100000,1000000,"ACTIVE");
        var body=Map.of("tps",1,"transactionType","NORMAL");
        var request=given().spec(GATEWAY).body(body);
        // when
        Response response=request.when().post("/api/simulator/terminal/start-continuous");
        // then — endpoint deliberately has empty 200 response, not fabricated JSON
        try {
            response.then().statusCode(200).body(equalTo(""));
            error(given().spec(GATEWAY).body(body).when().post("/api/simulator/terminal/start-continuous"),
                    422,"terminal-simulator","already running");
        } finally {
            given().spec(GATEWAY).when().post("/api/simulator/terminal/stop").then().statusCode(200).body(equalTo(""));
        }
    }
}
