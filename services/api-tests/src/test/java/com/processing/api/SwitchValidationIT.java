package com.processing.api;

import com.processing.api.support.*;
import io.restassured.response.Response;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.StatusFixtures.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** D19: RouteController omits @Valid. Verify that shared AuthorizationRequest constraints are inactive here.
 * The service result is controlled to isolate HTTP validation from downstream rejection by Authorization.
 */
@EnabledIfSystemProperty(named="api.statusFixtures",matches="true")
class SwitchValidationIT {
    static Stream<Arguments> invalidDtoInputs() {return InternalValidationTest.invalidAuth();}
    @AfterEach void restore() {reset();}
    @ParameterizedTest(name="Switch ignores DTO constraint: {0}={1}") @MethodSource("invalidDtoInputs")
    void missingValidAllowsInvalidDtoToReachService(String field,Object value) {
        // given - compare RouteController.routeTransaction (no @Valid) with AuthControllerImpl.authorize (@Valid)
        String pan=Data.pan();var valid=Data.auth(pan);var invalid=new LinkedHashMap<>(valid);invalid.put(field,value);
        var contract=new ContentNegotiationIT.Case("switch","POST","/api/internal/route","auth","routeService","route","auth",false);
        snapshot("switch","routeService","route",new ContentNegotiationIT().value(contract,valid,pan));
        var request=given().spec(http("switch")).body(invalid);
        // when - only one DTO field violates its declared constraint
        Response response=request.when().post("/api/internal/route");
        // then - the controller calls the service rather than producing a validation response; document D19
        response.then().statusCode(200).body("responseCode",equalTo("00")).body("status",equalTo("APPROVED"))
                .body("stan",equalTo(valid.get("stan"))).body("authCode",matchesPattern("[A-Z0-9]{6}"));
        matchedCalls("switch",1);
        record("switch","POST","/api/internal/route",200,"validation:switch-inactive-"+field+"-"+String.valueOf(value));
    }
}
