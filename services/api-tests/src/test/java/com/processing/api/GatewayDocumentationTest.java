package com.processing.api;

import io.restassured.response.Response;
import io.restassured.specification.SpecificationQuerier;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

class GatewayDocumentationTest {
    @ParameterizedTest
    @CsvSource(delimiter='|',value={
        "/switch-docs|/api/transactions;/health",
        "/logger-docs|/health;/api/transactions/search;/api/transactions/export;/api/dashboard/stats;/api/dashboard/recent;/api/dashboard/charts",
        "/terminal-docs|/api/simulator/terminal/stop;/api/simulator/terminal/start-continuous;/api/simulator/terminal/run;/health",
        "/merchant-docs|/api/simulator/merchant/run;/api/simulator/merchant/fee;/health;/api/simulator/merchants",
        "/cards-docs|/api/cards;/api/cards/{pan}/rollback;/api/cards/{pan}/reserve;/api/cards/generate;/api/cards/bulk-update;/api/cards/{pan};/api/bins;/api/bins/{bin};/health",
        "/v3/api-docs|/health"
    })
    void openApiDocument(String endpoint,String expectedPaths) {
        // given — Gateway application.yml routes + OpenApiGatewayFilterFactory + service controllers
        String gateway=SpecificationQuerier.query(GATEWAY).getBaseUri();
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().get(endpoint);
        // then — inspect the contract itself, including rewritten server and internal path hiding
        response.then().statusCode(200).contentType("application/json")
                .body("openapi",matchesPattern("3\\.[0-9]+\\.[0-9]+"))
                .body("info.title",not(emptyOrNullString())).body("info.version",not(emptyOrNullString()))
                .body("servers.url",hasItem(gateway));
        Map<String,Object> paths=response.jsonPath().getMap("paths");
        assertThat(paths.keySet(),containsInAnyOrder(expectedPaths.split(";")));
        assertThat(paths.keySet(),not(hasItem(containsString("/internal"))));
        if(endpoint.equals("/switch-docs")) {
            Map<String,Object> transaction=response.jsonPath().getMap("paths.'/api/transactions'");
            assertThat(transaction,hasKey("post"));
        }
    }

    @Test void yamlDocument() {
        // given — Springdoc YAML representation of the same Gateway document
        var request=given().spec(GATEWAY).accept("application/vnd.oai.openapi");
        // when
        Response response=request.when().get("/v3/api-docs.yaml");
        // then
        response.then().statusCode(200).contentType("application/vnd.oai.openapi")
                .body(containsString("openapi: 3.")).body(containsString("paths:"))
                .body(containsString("/health:")).body(containsString("operationId: health"));
    }

    @Test void swaggerConfiguration() {
        // given — springdoc.swagger-ui.urls in Gateway application.yml
        var request=given().spec(GATEWAY);
        // when
        Response response=request.when().get("/v3/api-docs/swagger-config");
        // then
        response.then().statusCode(200).contentType("application/json")
                .body("configUrl",equalTo("/v3/api-docs/swagger-config"))
                .body("urls",hasSize(6)).body("urls.url",containsInAnyOrder("/v3/api-docs","/switch-docs",
                        "/logger-docs","/terminal-docs","/merchant-docs","/cards-docs"))
                .body("urls.name",everyItem(not(emptyOrNullString())));
    }

    @Test void swaggerUiRedirectAndPage() {
        // given — springdoc.swagger-ui.path=/docs; UI resources are served through the redirect
        var request=given().spec(GATEWAY).accept("text/html").redirects().follow(false);
        // when
        Response response=request.when().get("/docs");
        // then
        response.then().statusCode(302).header("Location",endsWith("/webjars/swagger-ui/index.html"));
        given().spec(GATEWAY).accept("text/html").when().get("/docs").then().statusCode(200)
                .contentType("text/html").body(containsString("Swagger UI"))
                .body(containsString("swagger-ui-bundle.js"));
    }
}
