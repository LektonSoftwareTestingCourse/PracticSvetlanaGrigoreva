package com.processing.api;

import com.processing.api.support.*;
import com.sun.net.httpserver.HttpServer;
import io.restassured.response.Response;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import static com.processing.api.support.StatusFixtures.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** Only the service result is a fixture value. Controllers and HTTP message writers are production code.
 * This isolates content negotiation from business state and avoids writes when the response is rejected.
 */
@EnabledIfSystemProperty(named="api.statusFixtures",matches="true")
class ContentNegotiationIT {
    private HttpServer forwarding;
    record Case(String service,String method,String path,String body,String bean,String call,String value,boolean routed) { }
    static List<Case> cases() {
        return List.of(
            new Case("card-management","POST","/api/cards","card","cardService","createCard","card",true),
            new Case("card-management","GET","/api/cards","none","cardService","*","cards",true),
            new Case("card-management","GET","/api/cards/{pan}","none","cardService","getCard","card",true),
            new Case("card-management","PATCH","/api/cards/{pan}","patch","cardService","patchCard","card",true),
            new Case("card-management","POST","/api/cards/{pan}/reserve","reserve","cardService","reserve","card",true),
            new Case("card-management","POST","/api/cards/{pan}/rollback","rollback","cardService","rollback","card",true),
            new Case("card-management","POST","/api/cards/bulk-update","bulk","cardService","bulkUpdateStatus","zero",true),
            new Case("card-management","POST","/api/cards/generate","generate","cardGeneratorService","generate","card-list",true),
            new Case("card-management","GET","/api/bins","none","binIssuerService","getAll","bin-list",false),
            new Case("card-management","GET","/api/bins/{bin}","none","binIssuerService","getIssuerId","issuer",false),
            new Case("card-management","POST","/api/bins","bin","binIssuerService","create","bin",false),
            new Case("card-management","GET","/health","none","cardService","countAllCardsAndUpdate","zero",false),
            new Case("authorization","POST","/api/internal/authorize","auth","authServiceImpl","authorize","auth",false),
            new Case("authorization","POST","/api/internal/rollback","rollback","authServiceImpl","rollback","rollback",false),
            new Case("authorization","GET","/health","none","healthServiceImpl","healthCheckAllServices","health-map",false),
            new Case("switch","POST","/api/internal/route","auth","routeService","route","auth",true),
            new Case("switch","GET","/health","none","authorizationClient","checkHealth","ok",false),
            new Case("transaction-logger","POST","/api/internal/log","log","transactionService","store","stored",false),
            new Case("transaction-logger","GET","/api/transactions/search","none","transactionService","search","search",true),
            new Case("transaction-logger","GET","/api/dashboard/stats","none","transactionService","getStats","stats",true),
            new Case("transaction-logger","GET","/api/dashboard/recent","none","transactionService","getRecent","empty",true),
            new Case("transaction-logger","GET","/api/dashboard/charts","none","transactionService","getCharts","empty",true),
            new Case("transaction-logger","GET","/health","none","transactionRepository","count","zero",false),
            new Case("terminal-simulator","POST","/api/simulator/terminal/run","terminal","terminalSimulatorService","run","simulation",true),
            new Case("terminal-simulator","GET","/health","none","-","-","empty",false),
            new Case("merchant-acquirer","POST","/api/simulator/merchant/run","merchant","simulationService","run","simulation",true),
            new Case("merchant-acquirer","POST","/api/simulator/merchant/fee","fee","simulationService","getAcquirerFee","fee",true),
            new Case("merchant-acquirer","GET","/api/simulator/merchants","none","simulationService","getAllMerchants","empty",false),
            new Case("merchant-acquirer","GET","/health","none","simulationService","countMerchants","zero",false),
            new Case("bin-lookup","GET","/api/bin/{bin}","none","-","-","empty",false)
        );
    }
    static Stream<Arguments> directCases() {return cases().stream().map(Arguments::of);}
    static Stream<Arguments> gatewayCases() {return cases().stream().filter(Case::routed).map(Arguments::of);}
    @AfterEach void restore() {if(forwarding!=null) forwarding.stop(0);reset();}

    Object value(Case c,Map<String,Object> request,String pan) {
        var card=new LinkedHashMap<String,Object>();
        card.put("id",UUID.randomUUID().toString());card.put("pan",pan);card.put("bin","400000");
        card.put("cardholderName","API TEST");card.put("expiryDate","2030-12");card.put("status","ACTIVE");
        card.put("currencyCode","643");card.put("dailyLimit",1000);card.put("monthlyLimit",10000);
        card.put("availableBalance",1000);card.put("issuerId","ISS001");card.put("createdAt",Instant.now().toString());
        var auth=Map.of("mti","0100","stan",request.getOrDefault("stan",Data.stan()),"rrn",Data.rrn(),"authCode","AB1234",
                "responseCode","00","status","APPROVED","processingTimeMs",0);
        return switch(c.value()) {
            case "void" -> null; case "csv" -> "id,stan\n";
            case "card" -> card; case "card-list" -> List.of(card);
            case "cards" -> Map.of("getCards",List.of(card),"countCardsFiltered",1);
            case "zero" -> 0; case "issuer" -> "ISS001"; case "ok" -> "ok";
            case "bin" -> Map.of("bin","400000","issuerId","ISS001");
            case "bin-list","empty" -> List.of();
            case "auth" -> auth;
            case "rollback" -> Map.of("rrn",request.getOrDefault("rrn",Data.rrn()),"responseCode","00","status","APPROVED","processingTimeMs",0);
            case "health-map" -> Map.of("card-management","ok");
            case "stored" -> Map.of("storedTransaction",Map.of("id",request.get("id"),"status","stored"));
            case "search" -> Map.of("total",0,"transactions",List.of());
            case "stats" -> Map.of("totalTransactions",0,"approvedCount",0,"declinedCount",0,"approvalRate",0,
                    "totalAmount",0,"averageAmount",0,"avgProcessingTimeMs",0,"transactionsPerMinute",0);
            case "simulation" -> Map.of("totalSubmitted",1,"approved",1,"declined",0,"elapsedMs",0,"transactions",List.of(auth));
            case "fee" -> Map.of("acquirerFee",0);
            default -> throw new IllegalArgumentException(c.value());
        };
    }
    private record Probe(io.restassured.specification.RequestSpecification request, String path) { }
    private Probe prepare(Case c,boolean throughGateway) throws Exception {
        String pan=Data.pan();String path=c.path().replace("{pan}",pan).replace("{bin}","400000");
        if(throughGateway && c.service().equals("switch")) path="/api/transactions";
        Object body=body(c.body());
        @SuppressWarnings("unchecked") Map<String,Object> fields=body instanceof Map<?,?>?(Map<String,Object>)body:Map.of();
        if(!c.bean().equals("-")) snapshot(c.service(),c.bean(),c.call(),value(c,fields,pan));
        if(throughGateway) {
            var client=java.net.http.HttpClient.newHttpClient();
            forwarding=HttpServer.create(new InetSocketAddress("127.0.0.1",19110),0);
            forwarding.createContext("/",exchange->{
                try {
                    var input=exchange.getRequestBody().readAllBytes();
                    var uri=java.net.URI.create(System.getProperty("fixture."+c.service())+exchange.getRequestURI());
                    var forwarded=java.net.http.HttpRequest.newBuilder(uri).header("Content-Type","application/json")
                            .header("Accept",exchange.getRequestHeaders().getFirst("Accept"))
                            .method(exchange.getRequestMethod(),java.net.http.HttpRequest.BodyPublishers.ofByteArray(input)).build();
                    var actual=client.send(forwarded,java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                    actual.headers().firstValue("Content-Type").ifPresent(v->exchange.getResponseHeaders().set("Content-Type",v));
                    exchange.sendResponseHeaders(actual.statusCode(),actual.body().length);
                    try(var out=exchange.getResponseBody()){out.write(actual.body());}
                } catch(Exception e) {throw new java.io.IOException(e);}
            });
            forwarding.start();
        }
        var spec=throughGateway?http("gateway"):c.service().equals("bin-lookup")?Api.BIN:http(c.service());
        // given — first prove that the service fixture value is valid and that production JSON conversion succeeds
        var valid=given().spec(spec);if(body!=null) valid.body(body);
        Response control=valid.when().request(c.method(),path);
        control.then().statusCode(c.method().equals("POST")&&(c.body().equals("card")||c.body().equals("generate")||c.body().equals("bin")||c.body().equals("log"))?201:200)
                .contentType("application/json").body(not(emptyOrNullString()));
        var request=given().spec(spec).accept("application/xml");if(body!=null) request.body(body);
        if(throughGateway && c.service().equals("card-management") && c.method().equals("GET")) {
            // The cache key omits Accept: prove the observed cached 200, then use a new key for the 406 path.
            request.when().request(c.method(),path).then().statusCode(200).header("X-Cache",equalTo("HIT")).body(equalTo(control.asString()));
            record("gateway",c.method(),c.path(),200,"cache-key-ignores-accept-known-discrepancy");
            request=given().spec(spec).accept("application/xml").queryParam("contractProbe",UUID.randomUUID().toString());
        }
        return new Probe(request, path);
    }
    @ParameterizedTest(name="direct JSON contract {0}") @MethodSource("directCases")
    void directContentNegotiation(Case c) throws Exception {
        // given - confirm that the original controller can serialize its JSON control response
        var probe=prepare(c,false);

        // when
        Response rejected=probe.request().when().request(c.method(),probe.path());

        // then - the Spring MVC converter returns 406 with an empty body
        rejected.then().statusCode(406).body(equalTo(""));
        record(c.service(),c.method(),c.path(),406,"unsupported-media-type-with-valid-service-result");
    }

    @ParameterizedTest(name="Gateway JSON contract {0}") @MethodSource("gatewayCases")
    void gatewayContentNegotiation(Case c) throws Exception {
        // given - forward to the real controller through Gateway with Accept application/xml
        var probe=prepare(c,true);

        // when
        Response rejected=probe.request().when().request(c.method(),probe.path());

        // then - Gateway propagates the controller error and empty response
        rejected.then().statusCode(406).body(equalTo(""));
        record("gateway",c.method(),c.service().equals("switch")?"/api/transactions":c.path(),406,"unsupported-media-type-with-valid-service-result");
    }
}
