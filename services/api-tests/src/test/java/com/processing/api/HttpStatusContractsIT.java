package com.processing.api;

import com.processing.api.support.*;
import com.sun.net.httpserver.HttpServer;
import io.restassured.response.Response;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static com.processing.api.support.StatusFixtures.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/** HTTP against production controllers/advice in isolated JVMs; test-only dependency faults. */
@EnabledIfSystemProperty(named="api.statusFixtures",matches="true")
class HttpStatusContractsIT {
    private HttpServer upstream;
    @AfterEach void restoreDependencies() { if(upstream!=null) upstream.stop(0); reset(); }

    static Stream<Arguments> unexpectedFailures() {
        var rows=new ArrayList<Arguments>();
        for(String row:List.of("POST|/api/cards|card","GET|/api/cards|none","GET|/api/cards/{pan}|none",
                "PATCH|/api/cards/{pan}|patch","DELETE|/api/cards/{pan}|none","POST|/api/cards/{pan}/reserve|reserve",
                "POST|/api/cards/{pan}/rollback|rollback","POST|/api/cards/bulk-update|bulk","POST|/api/cards/generate|generate",
                "GET|/api/bins|none","GET|/api/bins/{bin}|none","POST|/api/bins|bin","DELETE|/api/bins/{bin}|none","GET|/health|none")) {
            String[] a=row.split("\\|");rows.add(Arguments.of("card-management",a[0],a[1],a[2],"card-management"));
        }
        for(String row:loggerEndpoints()) {
            String[] a=row.split("\\|");rows.add(Arguments.of("transaction-logger",a[0],a[1],a[2],"transaction-logger"));
        }
        for(String row:List.of("POST|/api/internal/authorize|auth","POST|/api/internal/rollback|rollback","GET|/health|none")) {
            String[] a=row.split("\\|");rows.add(Arguments.of("authorization",a[0],a[1],a[2],"spring"));
        }
        for(String row:List.of("POST|/api/internal/route|auth","GET|/health|none")) {
            String[] a=row.split("\\|");rows.add(Arguments.of("switch",a[0],a[1],a[2],"spring"));
        }
        for(String row:List.of("POST|/api/simulator/merchant/run|merchant","POST|/api/simulator/merchant/fee|fee",
                "GET|/api/simulator/merchants|none","GET|/health|none")) {
            String[] a=row.split("\\|");rows.add(Arguments.of("merchant-acquirer",a[0],a[1],a[2],"Merchant acquirer simulator"));
        }
        for(String row:List.of("POST|/api/simulator/terminal/run|terminal","POST|/api/simulator/terminal/start-continuous|continuous",
                "POST|/api/simulator/terminal/stop|none")) {
            String[] a=row.split("\\|");rows.add(Arguments.of("terminal-simulator",a[0],a[1],a[2],"terminal-simulator"));
        }
        rows.add(Arguments.of("gateway","GET","/health","none","spring"));
        return rows.stream();
    }

    @ParameterizedTest(name="{0} {1} {2} -> 500") @MethodSource("unexpectedFailures")
    void unexpectedExceptionUsesRealHandler(String service,String method,String path,String kind,String owner) {
        // given — production GlobalExceptionHandler / Spring default error handling; unexpected service failure
        fault(service,"runtime");
        // when
        Response response=request(service,method,path,kind);
        // then — never substitute a canned HTTP 500 response for the production handler
        response.then().statusCode(500).contentType("application/json");
        if(owner.equals("spring")) response.then().body("status",equalTo(500)).body("error",equalTo("Internal Server Error"))
                .body("path",startsWith(path.split("\\{")[0])).body("timestamp",notNullValue());
        else response.then().body("serviceName",equalTo(owner)).body("error",not(emptyOrNullString()))
                .body("message",not(emptyOrNullString())).body("timestamp",notNullValue());
        record(service,method,path,500,"unexpected-application-exception");
    }

    static List<String> loggerEndpoints() {
        return List.of("POST|/api/internal/log|log","GET|/api/transactions/search|none","GET|/api/transactions/export|none",
                "GET|/api/dashboard/stats|none","GET|/api/dashboard/recent|none","GET|/api/dashboard/charts|none","GET|/health|none");
    }
    static Stream<Arguments> databaseFailures() {return loggerEndpoints().stream().map(s->Arguments.of((Object[])s.split("\\|")));}

    @ParameterizedTest(name="Logger {0} {1} -> 503") @MethodSource("databaseFailures")
    void databaseAccessFailureIs503(String method,String path,String kind) {
        // given — Logger advice maps DataAccessException to 503 with a bounded retry hint
        fault("transaction-logger","data-access");
        // when
        Response response=request("transaction-logger",method,path,kind);
        // then
        response.then().statusCode(503).body("serviceName",equalTo("transaction-logger"))
                .body("error",equalTo("Database operation failed"))
                .body("message",equalTo("Transaction logger database is unavailable"))
                .body("retryAfterMs",equalTo("1000")).body("timestamp",notNullValue());
        record("transaction-logger",method,path,503,"data-access-failure-at-repository-boundary");
    }

    @ParameterizedTest @CsvSource({"/api/simulator/terminal/run,terminal", "/api/simulator/terminal/start-continuous,continuous"})
    void terminalDependencyConnectionFailure(String path,String kind) {
        // given — Terminal GlobalExceptionHandler.handleResourceAccess
        fault("terminal-simulator","resource-access");
        // when
        Response response=request("terminal-simulator","POST",path,kind);
        // then
        response.then().statusCode(503).body("serviceName",equalTo("terminal-simulator"))
                .body("error",equalTo("Resource access")).body("message",containsString("Injected HTTP contract"));
        record("terminal-simulator","POST",path,503,"dependency-connection-failure");
    }

    @ParameterizedTest @CsvSource({"/api/simulator/terminal/run,terminal", "/api/simulator/terminal/start-continuous,continuous"})
    void terminalDependencyProtocolFailure(String path,String kind) {
        // given — Terminal GlobalExceptionHandler.handleRestClient
        fault("terminal-simulator","rest-client");
        // when
        Response response=request("terminal-simulator","POST",path,kind);
        // then
        response.then().statusCode(502).body("serviceName",equalTo("terminal-simulator"))
                .body("error",equalTo("Gateway communication error")).body("message",containsString("Injected HTTP contract"));
        record("terminal-simulator","POST",path,502,"dependency-protocol-failure");
    }

    @ParameterizedTest @CsvSource({"/api/simulator/terminal/run,terminal,404", "/api/simulator/terminal/start-continuous,continuous,404",
            "/api/simulator/terminal/run,terminal,413", "/api/simulator/terminal/start-continuous,continuous,413"})
    void terminalPreservesDependencyClientStatus(String path,String kind,int code) {
        // given — Terminal advice preserves HttpClientErrorException status (CMS list can reject its page limit)
        fault("terminal-simulator","http-"+code);
        // when
        Response response=request("terminal-simulator","POST",path,kind);
        // then
        response.then().statusCode(code).body("serviceName",equalTo("terminal-simulator"))
                .body("error",equalTo("Http connection error")).body("message",containsString("Injected HTTP contract"));
        record("terminal-simulator","POST",path,code,"dependency-http-client-status");
    }

    @Test void terminalWithoutUsableCards() {
        // given — CardRegistry throws IllegalStateException when it has no cards
        fault("terminal-simulator","illegal-state");
        // when
        Response response=request("terminal-simulator","POST","/api/simulator/terminal/run","terminal");
        // then
        response.then().statusCode(422).body("error",equalTo("Illegal state"))
                .body("serviceName",equalTo("terminal-simulator")).body("message",containsString("Injected HTTP contract"));
        record("terminal-simulator","POST","/api/simulator/terminal/run",422,"no-usable-cards");
    }

    @Test void merchantUpstreamFailureIs502() {
        // given — Merchant advice maps ExternalServiceException and retains the dependency owner
        fault("merchant-acquirer","external");
        // when
        Response response=request("merchant-acquirer","POST","/api/simulator/merchant/run","merchant");
        // then
        response.then().statusCode(502).body("serviceName",equalTo("API Gateway"))
                .body("error",equalTo("External service error")).body("message",containsString("Injected HTTP contract"))
                .body("retryAfterMs",equalTo("1000"));
        record("merchant-acquirer","POST","/api/simulator/merchant/run",502,"external-dependency-failure");
    }

    static Stream<Arguments> unavailableGatewayRoutes() {
        return Stream.of("POST|/api/transactions|auth|switch","POST|/api/cards|card|cardManagement","GET|/api/cards|none|cardManagement",
            "GET|/api/cards/{pan}|none|cardManagement","PATCH|/api/cards/{pan}|patch|cardManagement","DELETE|/api/cards/{pan}|none|cardManagement",
            "POST|/api/cards/{pan}/reserve|reserve|cardManagement","POST|/api/cards/{pan}/rollback|rollback|cardManagement",
            "POST|/api/cards/bulk-update|bulk|cardManagement","POST|/api/cards/generate|generate|cardManagement",
            "GET|/api/transactions/search|none|logger","GET|/api/transactions/export|none|logger","GET|/api/dashboard/stats|none|logger",
            "GET|/api/dashboard/recent|none|logger","GET|/api/dashboard/charts|none|logger",
            "POST|/api/simulator/terminal/run|terminal|terminalSimulator","POST|/api/simulator/terminal/start-continuous|continuous|terminalSimulator",
            "POST|/api/simulator/terminal/stop|none|terminalSimulator","POST|/api/simulator/merchant/run|merchant|merchantSimulator",
            "POST|/api/simulator/merchant/fee|fee|merchantSimulator").map(s->Arguments.of((Object[])s.split("\\|")));
    }

    @ParameterizedTest(name="Gateway {0} {1} -> 503") @MethodSource("unavailableGatewayRoutes")
    void gatewayCannotConnectToDependency(String method,String path,String kind,String owner) {
        // given — all fixture Gateway routes point to an unbound local HTTP port; main services stay running
        fault("gateway","none");
        // when
        Response response=request("gateway",method,path,kind);
        // then
        response.then().statusCode(503).body("error",equalTo("SERVICE_UNAVAILABLE"))
                .body("serviceName",equalTo(owner)).body("message",containsString("temporarily unavailable"));
        record("gateway",method,path,503,"actual-upstream-connection-refused");
    }

    @Test void gatewayHealthDegraded() {
        // given — production HealthClient cannot connect to any of the four dependencies
        fault("gateway","none");
        // when
        Response response=request("gateway","GET","/health","none");
        // then
        response.then().statusCode(503).body("status",equalTo("degraded"))
                .body("service",equalTo("gateway")).body("services.switch",equalTo("unavailable"));
        record("gateway","GET","/health",503,"dependency-health-connection-refused");
    }

    static Stream<Arguments> proxyDocs() {
        return Stream.of("/switch-docs","/logger-docs","/terminal-docs","/merchant-docs","/cards-docs").map(Arguments::of);
    }

    @ParameterizedTest(name="GET {0} during Gateway shutdown returns 503")
    @MethodSource("proxyDocs")
    void openApiDuringGatewayShutdown(String path) {
        // given — GracefulShutdownFilter reads the shutdown flag before contacting the upstream.
        // The isolated Gateway uses a two-second drain period (ShutdownProperties.retryAfterSeconds).
        snapshot("gateway", "gracefulShutdownState", "isShuttingDown", true);
        var request = given().spec(http("gateway"));

        // when
        Response response = request.when().get(path);

        // then
        response.then().statusCode(503).contentType("application/json")
                .header("Retry-After", equalTo("2"))
                .body("error", equalTo("SERVICE_UNAVAILABLE"))
                .body("serviceName", equalTo("gateway"))
                .body("message", equalTo("Gateway is shutting down, retry later"));
        matchedCalls("gateway", 1);
        record("gateway", "GET", path, response.statusCode(), "gateway-graceful-shutdown");
    }

    @ParameterizedTest @MethodSource("proxyDocs")
    void malformedUpstreamOpenApiIs502(String path) throws Exception {
        // given — OpenApiGatewayFilterFactory catches malformed upstream JSON
        upstream=HttpServer.create(new InetSocketAddress("127.0.0.1",19110),0);
        upstream.createContext("/",exchange->{
            byte[] body="{malformed".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(200,body.length);
            try(var output=exchange.getResponseBody()) {output.write(body);}
        });
        upstream.start();
        // when
        Response response=request("gateway","GET",path,"none");
        // then
        response.then().statusCode(502).body("error",equalTo("Bad Gateway"))
                .body("message",equalTo("Error reading OpenApi json response")).body("serviceName",equalTo("gateway"));
        record("gateway","GET",path,502,"malformed-upstream-openapi");
    }

    @ParameterizedTest @MethodSource("proxyDocs")
    void unavailableOpenApiCurrentlyUsesDefault500(String path) {
        // given — docs routes lack serviceName metadata, so DownstreamErrorFilter cannot translate connection failure
        // Known discrepancy: business routes use 503; this test records the actual Spring 500 and its ownership/path.
        // when
        Response response=request("gateway","GET",path,"none");
        // then
        response.then().statusCode(500).body("status",equalTo(500)).body("error",equalTo("Internal Server Error"))
                .body("path",equalTo(path)).body("timestamp",notNullValue());
        record("gateway","GET",path,500,"docs-route-without-service-metadata");
    }

    @Test void binLookupNotFound() {
        // given — BinLookupController has no entry for this BIN
        var request=given().spec(Api.BIN);
        // when
        Response response=request.when().get("/api/bin/999999");
        // then
        response.then().statusCode(404).body(equalTo(""));
        record("bin-lookup","GET","/api/bin/{bin}",404,"unknown-bin");
    }
    @Test void binLookupArtificialFailure() {
        // given — BinLookupController exposes fail=true specifically for dependency fault scenarios
        var request=given().spec(Api.BIN).queryParam("fail",true);
        // when
        Response response=request.when().get("/api/bin/400000");
        // then
        response.then().statusCode(500).body(equalTo(""));
        record("bin-lookup","GET","/api/bin/{bin}",500,"documented-fail-query-parameter");
    }
    @Test void binLookupInvalidQueryType() {
        // given — integer delay parameter binding; no artificial sleep is used
        var request=given().spec(Api.BIN).queryParam("delay","NOT_AN_INTEGER");
        // when
        Response response=request.when().get("/api/bin/400000");
        // then
        response.then().statusCode(400).body("status",equalTo(400)).body("error",equalTo("Bad Request"))
                .body("path",equalTo("/api/bin/400000"));
        record("bin-lookup","GET","/api/bin/{bin}",400,"query-parameter-binding");
    }

    @ParameterizedTest @ValueSource(strings={"/health","/v3/api-docs","/v3/api-docs.yaml","/v3/api-docs/swagger-config",
            "/actuator","/actuator/health","/actuator/health/ping","/actuator/info","/actuator/metrics",
            "/actuator/metrics/jvm.memory.used","/actuator/prometheus"})
    void unsupportedResponseMediaTypeIs406(String path) {
        // given — Springdoc/Actuator handlers only produce their declared media types
        var request=given().spec(http("gateway")).accept("application/xml");
        // when
        Response response=request.when().get(path);
        // then
        response.then().statusCode(406).body("status",equalTo(406)).body("error",equalTo("Not Acceptable"))
                .body("path",equalTo(path)).body("timestamp",notNullValue());
        record("gateway","GET",normalizeManagementPath(path),406,"unsupported-response-media-type");
    }

    @ParameterizedTest @ValueSource(strings={"/actuator/health/NOT_A_COMPONENT","/actuator/metrics/NOT_A_METRIC"})
    void missingManagementItemIs404(String path) {
        // given — Actuator discovery templates accept names, but no such item exists
        var request=given().spec(http("gateway"));
        // when
        Response response=request.when().get(path);
        // then — an empty 404 body is the actual built-in endpoint contract
        response.then().statusCode(404).body(equalTo(""));
        record("gateway","GET",normalizeManagementPath(path),404,"unknown-management-item");
    }

    @Test void invalidMetricTagIs400() {
        // given — MetricsEndpoint expects tag values in key:value format
        var request=given().spec(http("gateway")).queryParam("tag","NOT_A_TAG_PAIR");
        // when
        Response response=request.when().get("/actuator/metrics/jvm.memory.used");
        // then
        response.then().statusCode(400).body("status",equalTo(400)).body("error",equalTo("Bad Request"))
                .body("path",equalTo("/actuator/metrics/jvm.memory.used"));
        record("gateway","GET","/actuator/metrics/{requiredMetricName}",400,"invalid-tag-syntax");
    }

    @ParameterizedTest @ValueSource(strings={"/actuator/health","/actuator/health/diskSpace"})
    void unhealthyIndicatorIs503(String path) {
        // given — only the isolated Gateway uses diskspace.threshold=1000TB; no real disk exhaustion
        var request=given().spec(http("gateway"));
        // when
        Response response=request.when().get(path);
        // then
        response.then().statusCode(503).body("status",equalTo("DOWN"));
        if(path.endsWith("diskSpace")) response.then().body("details.threshold",notNullValue()).body("details.free",notNullValue());
        else response.then().body("components.diskSpace.status",equalTo("DOWN"));
        record("gateway","GET",normalizeManagementPath(path),503,"controlled-health-indicator-threshold");
    }

    private static String normalizeManagementPath(String path) {
        if(path.startsWith("/actuator/health/")) return "/actuator/health/{*path}";
        if(path.startsWith("/actuator/metrics/")) return "/actuator/metrics/{requiredMetricName}";
        return path;
    }

    @ParameterizedTest @CsvSource({"authorization,/api/internal/authorize", "authorization,/api/internal/rollback", "switch,/api/internal/route"})
    void unsupportedRequestMediaTypeIs415(String service,String path) {
        // given — these controllers use Spring's default unsupported media type response
        var request=given().spec(http(service)).contentType("text/plain").body("not a JSON request");
        // when
        Response response=request.when().post(path);
        // then
        response.then().statusCode(415).body("status",equalTo(415)).body("error",equalTo("Unsupported Media Type"))
                .body("path",equalTo(path));
        record(service,"POST",path,415,"unsupported-request-media-type");
    }

    @Test void authorizationHealthDegradedIs503() {
        // given — only the isolated Authorization health dependency URL points to the unbound stub port
        var request=given().spec(http("authorization"));
        // when
        Response response=request.when().get("/health");
        // then
        response.then().statusCode(503).body("status",equalTo("degraded"))
                .body("service",equalTo("authorization")).body("dependencies.size()",greaterThanOrEqualTo(1));
        record("authorization","GET","/health",503,"health-dependency-connection-refused");
    }

    @Test void invalidBinIssuerBodyIs400() {
        // given — CreateBinIssuerRequest @Bin; only BIN length is invalid
        var request=given().spec(http("card-management")).body(Map.of("bin","123","issuerId","APITEST"));
        // when
        Response response=request.when().post("/api/bins");
        // then
        response.then().statusCode(400).body("serviceName",equalTo("card-management"))
                .body("error",equalTo("MethodArgumentNotValidException")).body("message",not(emptyOrNullString()));
        record("card-management","POST","/api/bins",400,"bin-field-validation");
    }

    @Test void generateUnknownBinIs404() {
        // given — confirm absence through API; generation fails before persisting any cards
        given().spec(http("card-management")).when().get("/api/bins/999999").then().statusCode(404)
                .body("error",equalTo("BinNotFoundException"));
        var request=given().spec(http("card-management")).body(Map.of("count",1,"bins",List.of("999999")));
        // when
        Response response=request.when().post("/api/cards/generate");
        // then
        response.then().statusCode(404).body("serviceName",equalTo("card-management"))
                .body("error",equalTo("BinNotFoundException")).body("message",not(emptyOrNullString()));
        record("card-management","POST","/api/cards/generate",404,"unknown-bin-on-generation");
    }

    private void forwardToProductionFixture(String service) throws Exception {
        var client=java.net.http.HttpClient.newHttpClient();
        upstream=HttpServer.create(new InetSocketAddress("127.0.0.1",19110),0);
        upstream.createContext("/",exchange->{
            try {
                var uri=java.net.URI.create(System.getProperty("fixture."+service)+exchange.getRequestURI());
                byte[] input=exchange.getRequestBody().readAllBytes();
                var forwarded=java.net.http.HttpRequest.newBuilder(uri).header("Content-Type",exchange.getRequestHeaders().getFirst("Content-Type"))
                        .header("Accept","application/json").method(exchange.getRequestMethod(),
                                java.net.http.HttpRequest.BodyPublishers.ofByteArray(input)).build();
                var actual=client.send(forwarded,java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                exchange.getResponseHeaders().set("Content-Type",actual.headers().firstValue("Content-Type").orElse("application/json"));
                exchange.sendResponseHeaders(actual.statusCode(),actual.body().length);
                try(var output=exchange.getResponseBody()) {output.write(actual.body());}
            } catch(Exception e) {throw new java.io.IOException(e);}
        });
        upstream.start();
    }
    private static String productionService(String owner) {
        return switch(owner) {
            case "cardManagement" -> "card-management"; case "logger" -> "transaction-logger";
            case "terminalSimulator" -> "terminal-simulator"; case "merchantSimulator" -> "merchant-acquirer";
            default -> owner;
        };
    }

    @ParameterizedTest(name="Gateway forwards real 500: {0} {1}") @MethodSource("unavailableGatewayRoutes")
    void gatewayPreservesProduction500(String method,String path,String kind,String owner) throws Exception {
        // given — real downstream controller/advice emits 500; proxy only transports that actual response
        String service=productionService(owner);
        fault(service,"runtime"); forwardToProductionFixture(service);
        // when
        Response response=request("gateway",method,path,kind);
        // then
        response.then().statusCode(500).body("error",not(emptyOrNullString())).body("timestamp",notNullValue());
        if(service.equals("switch")) response.then().body("status",equalTo(500)).body("path",equalTo("/api/internal/route"));
        else response.then().body("serviceName",equalTo(switch(service) {
            case "merchant-acquirer" -> "Merchant acquirer simulator"; default -> service;
        })).body("message",not(emptyOrNullString()));
        record("gateway",method,path,500,"real-downstream-controller-500-forwarded");
    }

    @ParameterizedTest @ValueSource(strings={"/api/transactions/search","/api/transactions/export",
            "/api/dashboard/stats","/api/dashboard/recent","/api/dashboard/charts"})
    void gatewayPreservesLogger503(String path) throws Exception {
        // given — actual Logger ErrorResponse differs from Gateway's own unavailable-connection ErrorResponse
        fault("transaction-logger","data-access"); forwardToProductionFixture("transaction-logger");
        // when
        Response response=request("gateway","GET",path,"none");
        // then
        response.then().statusCode(503).body("error",equalTo("Database operation failed"))
                .body("message",equalTo("Transaction logger database is unavailable"))
                .body("serviceName",equalTo("transaction-logger")).body("retryAfterMs",equalTo("1000"));
        record("gateway","GET",path,503,"real-logger-data-access-response-forwarded");
    }

    @ParameterizedTest @CsvSource({"/api/simulator/terminal/run,terminal,terminal-simulator,rest-client,terminal-simulator",
            "/api/simulator/terminal/start-continuous,continuous,terminal-simulator,rest-client,terminal-simulator",
            "/api/simulator/merchant/run,merchant,merchant-acquirer,external,API Gateway"})
    void gatewayPreservesSimulator502(String path,String kind,String service,String mode,String errorOwner) throws Exception {
        // given — production simulator advice constructs the dependency-specific 502 response
        fault(service,mode); forwardToProductionFixture(service);
        // when
        Response response=request("gateway","POST",path,kind);
        // then
        response.then().statusCode(502).body("serviceName",equalTo(errorOwner))
                .body("error",not(emptyOrNullString())).body("message",containsString("Injected HTTP contract"));
        record("gateway","POST",path,502,"real-simulator-dependency-failure-forwarded");
    }

    @ParameterizedTest @CsvSource({"/api/simulator/terminal/run,terminal,404", "/api/simulator/terminal/start-continuous,continuous,404",
            "/api/simulator/terminal/run,terminal,413", "/api/simulator/terminal/start-continuous,continuous,413",
            "/api/simulator/terminal/run,terminal,422"})
    void gatewayPreservesTerminalRejection(String path,String kind,int status) throws Exception {
        // given — Gateway must preserve the actual terminal handler's rejection body as well as its status
        fault("terminal-simulator",status==422?"illegal-state":"http-"+status);
        forwardToProductionFixture("terminal-simulator");
        // when
        Response response=request("gateway","POST",path,kind);
        // then
        response.then().statusCode(status).body("serviceName",equalTo("terminal-simulator"))
                .body("error",equalTo(status==422?"Illegal state":"Http connection error"))
                .body("message",containsString("Injected HTTP contract"));
        record("gateway","POST",path,status,"real-terminal-rejection-forwarded");
    }

    @Test void gatewayPreservesSwitchUnsupportedContentType() throws Exception {
        // given — valid JSON passes Gateway validation; Switch rejects text/plain before calling its service
        forwardToProductionFixture("switch");
        String body=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().writeValueAsString(Data.auth(Data.pan()));
        var request=given().spec(http("gateway")).contentType("text/plain").body(body);
        // when
        Response response=request.when().post("/api/transactions");
        // then
        response.then().statusCode(415).body("status",equalTo(415)).body("error",equalTo("Unsupported Media Type"))
                .body("path",equalTo("/api/internal/route"));
        record("gateway","POST","/api/transactions",415,"real-switch-unsupported-content-type-forwarded");
    }

    @Test void malformedInternalSwitchJsonIs400() {
        // given вЂ” decoding fails before RouteService, so no authorization or publication takes place
        var request=given().spec(http("switch")).body("{");
        // when
        Response response=request.when().post("/api/internal/route");
        // then
        response.then().statusCode(400).body("status",equalTo(400)).body("error",equalTo("Bad Request"))
                .body("path",equalTo("/api/internal/route"));
        record("switch","POST","/api/internal/route",400,"malformed-json-before-service");
    }

    @Test void authorizationLimitRepositoryFailure() {
        // given — AuthServiceImpl catches a repository failure; its controller currently maps DB_UNAVAILABLE to 400
        String pan=Api.activeCard(1000,1000,10000,"ACTIVE");
        fault("authorization","data-access","limitUsageRepository","upsertLimitUsage");
        var request=given().spec(http("authorization")).body(Data.auth(pan));
        // when
        Response response=request.when().post("/api/internal/authorize");
        // then — source: DeclineOutcome.DB_UNAVAILABLE + AuthControllerImpl default branch
        response.then().statusCode(400).body("responseCode",equalTo("96"))
                .body("declineReason",equalTo("DB_UNAVAILABLE")).body("status",equalTo("DECLINED"));
        record("authorization","POST","/api/internal/authorize",400,"actual-limit-repository-catch-branch");
    }
}
