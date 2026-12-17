package com.processing.api;

import com.fasterxml.jackson.databind.*;
import com.processing.api.support.*;
import com.sun.net.httpserver.HttpServer;
import io.restassured.response.Response;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.StatusFixtures.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** HTTP validation of original DTOs/controllers. Success snapshots stop writes and expensive simulation only.
 * Cross-field/service guards use live methods in explicitly identified tests below.
 */
@EnabledIfSystemProperty(named="api.statusFixtures",matches="true")
class ValidationContractsIT {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final JsonNode CATALOG=readCatalog();
    private HttpServer gatewayDependency;
    private static JsonNode readCatalog() {
        try(var in=ValidationContractsIT.class.getResourceAsStream("/validation-cases.json")) {return JSON.readTree(in);}
        catch(Exception e) {throw new IllegalStateException(e);}
    }
    static Stream<Arguments> validationCases() {
        return StreamSupport.stream(CATALOG.get("cases").spliterator(),false).map(c->Arguments.of(c.get("id").asText(),c));
    }
    @AfterEach void restore() {if(gatewayDependency!=null) gatewayDependency.stop(0);reset();}
    @SuppressWarnings("unchecked") private Map<String,Object> baseBody(String kind,String pan) {
        Object initial=body(kind);
        var result=initial==null?new LinkedHashMap<String,Object>():new LinkedHashMap<>((Map<String,Object>)initial);
        if(result.containsKey("pan")) result.put("pan",pan);
        return result;
    }
    private void gatewaySuccess(String id) throws Exception {
        gatewayDependency=HttpServer.create(new InetSocketAddress("127.0.0.1",19110),0);
        gatewayDependency.createContext("/",e->{
            e.getRequestBody().readAllBytes();
            byte[] out=JSON.writeValueAsBytes(Map.of("validationProbe",id,"status","APPROVED","responseCode","00"));
            e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,out.length);
            try(var stream=e.getResponseBody()){stream.write(out);}
        });gatewayDependency.start();
    }
    private void assertError(Response r,JsonNode c,JsonNode m,String path) {
        String service=m.get("service").asText();
        r.then().contentType("application/json").body("error",not(emptyOrNullString())).body("timestamp",notNullValue());
        if(service.equals("authorization")) {
            // D03: original Spring error body lacks field/rule diagnostics; retain explicit ownership/path assertions.
            r.then().body("status",equalTo(c.get("expectedStatus").asInt())).body("path",equalTo(path));return;
        }
        r.then().body("serviceName",equalTo(service.equals("merchant-acquirer")?"Merchant acquirer simulator":service));
        String message=r.path("message");
        if(c.get("field").asText().equals("$range")) {r.then().body("message",equalTo(""));return;} // D04
        r.then().body("message",not(emptyOrNullString()));
        if(service.equals("gateway")) {
            r.then().body("error",equalTo("VALIDATION_ERROR"));
            if(!c.get("binding").asBoolean()) r.then().body("message",containsString(c.get("field").asText()));
            return;
        }
        if(!c.get("binding").asBoolean() && c.get("messages").size()>0) {
            var fragments=new ArrayList<String>();c.get("messages").forEach(x->fragments.add(x.asText().toLowerCase(Locale.ROOT)));
            org.junit.jupiter.api.Assertions.assertTrue(fragments.stream().anyMatch(x->message.toLowerCase(Locale.ROOT).contains(x)),
                    ()->"Wrong rule diagnostic: "+message+"; expected one of "+fragments);
        }
        if(service.equals("transaction-logger")&&!c.get("binding").asBoolean())
            r.then().body("message",containsString(c.get("field").asText()));
    }
    @ParameterizedTest(name="{0}") @MethodSource("validationCases")
    void everyInputRule(String id,JsonNode c) throws Exception {
        // given - exact rule and declaration source are recorded in validation-cases.json
        JsonNode m=CATALOG.get("models").get(c.get("model").asText());
        String service=m.get("service").asText(),field=c.get("field").asText(),where=c.get("location").asText();
        String pan=Data.pan(),path=m.get("path").asText().replace("{pan}",pan);
        String method=m.get("method").asText();boolean valid=c.get("valid").asBoolean(),live=c.get("live").asBoolean();
        var initial=baseBody(m.get("body").asText(),pan);var input=new LinkedHashMap<>(initial);var query=new LinkedHashMap<String,Object>();
        Object value=JSON.convertValue(c.get("value"),Object.class);
        if(where.equals("body")) {
            if(field.equals("$raw")||field.equals("$control")) { /* raw/control requests are handled below */ }
            else if(field.equals("$body")) {input.clear();input.putAll(JSON.convertValue(c.get("value"),Map.class));}
            else {
                if(c.get("omit").asBoolean())input.remove(field);else input.put(field,value);
                if(c.get("model").asText().equals("cards-bulk") && field.equals("bins"))input.remove("pans");
            }
        } else if(where.equals("query")) {
            if(field.equals("$range"))query.putAll(JSON.convertValue(c.get("value"),Map.class));
            else if(!c.get("omit").asBoolean())query.put(field,value);
        } else {path=m.get("path").asText().replace("{pan}",value.toString());}
        if(service.equals("gateway")) gatewaySuccess(id);
        else if(!live) {
            var contract=new ContentNegotiationIT.Case(service,method,path,m.get("body").asText(),m.get("bean").asText(),
                    m.get("call").asText(),m.get("value").asText(),false);
            snapshot(service,contract.bean(),contract.call(),new ContentNegotiationIT().value(contract,initial,pan));
        }
        if(live && valid && c.get("model").asText().equals("cards-query")) query.put("issuerId","VALBOUND");
        var request=given().spec(http(service)).queryParams(query);
        if(field.equals("$raw"))request.body(value.toString());
        else if(!method.equals("GET")&&!method.equals("DELETE"))request.body(input);
        // when - one field/class changes; other request inputs remain valid
        Response response=request.when().request(method,path);
        // then - validate the body as well as the precise status and that validation precedes service invocation
        response.then().statusCode(c.get("expectedStatus").asInt());
        if(valid) {
            if(m.get("value").asText().equals("void"))response.then().body(equalTo(""));
            else response.then().body(not(emptyOrNullString()));
            if(service.equals("gateway"))response.then().body("validationProbe",equalTo(id));
        } else assertError(response,c,m,path);
        if(!service.equals("gateway")&&!live) matchedCalls(service,valid?(m.get("call").asText().equals("*")?2:1):0);
        record(service,method,m.get("path").asText(),response.statusCode(),"validation:"+id);
    }

    @ParameterizedTest @ValueSource(ints={9999,10000,10001})
    void generatorMaximumIsCheckedByRealService(int count) {
        // given - CardGeneratorService maxCount=10000; intercept persistence AFTER the real maximum check
        snapshot("card-management","cardService","createCards",List.of());
        var request=given().spec(http("card-management")).body(Map.of("count",count,"bins",List.of("400000")));
        // when
        Response response=request.when().post("/api/cards/generate");
        // then - lower/equal boundary reaches createCards; the excessive value must not reach it
        if(count<=10000) {response.then().statusCode(201).body("generated",equalTo(0)).body("cards",hasSize(0));matchedCalls("card-management",1);}
        else {Api.error(response,400,"card-management","10000");matchedCalls("card-management",0);}
        record("card-management","POST","/api/cards/generate",response.statusCode(),"validation:generator-max-"+count);
    }
    @ParameterizedTest @ValueSource(ints={9999,10000,10001})
    void patchLimitRelationUsesRealDomain(int daily) {
        // given - Card.withData compares daily/monthly limits; use a real own card and real service
        String pan=Api.activeCard(1000,1000,10000,"ACTIVE");
        var request=given().spec(http("card-management")).body(Map.of("dailyLimit",daily));
        // when
        Response response=request.when().patch("/api/cards/"+pan);
        // then
        if(daily<=10000) response.then().statusCode(200).body("dailyLimit",equalTo(daily)).body("monthlyLimit",equalTo(10000));
        else Api.error(response,400,"card-management","Daily limit can not be larger than monthly limit");
        record("card-management","PATCH","/api/cards/{pan}",response.statusCode(),"validation:daily-monthly-relation-"+daily);
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void nullableReserveAmountReachesActualFailure(boolean omit) {
        // given - @Positive alone permits null; original service fails before completing the reservation (D17)
        String pan=Api.activeCard(1000,1000,10000,"ACTIVE");
        var payload=new LinkedHashMap<String,Object>();payload.put("rrn",Data.rrn());if(!omit)payload.put("amount",null);
        var request=given().spec(http("card-management")).body(payload);
        // when
        Response response=request.when().post("/api/cards/"+pan+"/reserve");
        // then - expose the missing requiredness as a documented contract defect, without inventing a 400
        Api.error(response,500,"card-management","");
        given().spec(Api.CARDS).when().get("/api/cards/"+pan).then().statusCode(200).body("availableBalance",equalTo(1000));
        record("card-management","POST","/api/cards/{pan}/reserve",500,"validation:nullable-reserve-amount-"+omit);
    }

    @ParameterizedTest @ValueSource(strings={"A","AAAAA","AAAAAA","AAAAAAAAAA","AAAAAAAAAAA","abcdef","ABC@12","","<NULL>","<MISSING>"})
    void issuerAnnotationIsNotAnActiveConstraint(String value) {
        // given - IssuerId lacks @Constraint and runtime retention; use original service, inspect actual persistence via API (D18)
        String bin;
        do {bin="8"+Data.stan().substring(1);} while(given().spec(Api.CARDS).when().get("/api/bins/"+bin)
                .then().statusCode(anyOf(is(200),is(404))).extract().statusCode()==200);
        var payload=new LinkedHashMap<String,Object>();payload.put("bin",bin);
        if(!value.equals("<MISSING>"))payload.put("issuerId",value.equals("<NULL>")?null:value);
        var request=given().spec(http("card-management")).body(payload);
        // when
        Response response=request.when().post("/api/bins");
        // then - short/lowercase/empty values reach storage; too-long/null fail after validation
        boolean saved=value.length()<=10&&!value.equals("<NULL>")&&!value.equals("<MISSING>");
        try {
            if(saved) {
                response.then().statusCode(201).body("bin",equalTo(bin)).body("issuerId",equalTo(value));
                given().spec(Api.CARDS).when().get("/api/bins/"+bin).then().statusCode(200).body("issuerId",equalTo(value));
            } else Api.error(response,500,"card-management","");
        } finally {
            if(response.statusCode()==201)given().spec(Api.CARDS).when().delete("/api/bins/"+bin).then().statusCode(204);
        }
        record("card-management","POST","/api/bins",response.statusCode(),"validation:inactive-issuer-constraint-"+value);
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void nullableBinIsRejectedAfterDtoValidation(boolean omit) {
        // given - @Bin permits null and has no @NotBlank; the original service cannot store a null primary key (D17)
        var payload=new LinkedHashMap<String,Object>();payload.put("issuerId","VALTEST");if(!omit)payload.put("bin",null);
        var request=given().spec(http("card-management")).body(payload);
        // when
        Response response=request.when().post("/api/bins");
        // then
        Api.error(response,500,"card-management","");
        record("card-management","POST","/api/bins",500,"validation:nullable-bin-"+omit);
    }
}
