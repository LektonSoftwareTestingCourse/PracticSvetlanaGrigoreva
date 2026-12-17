package com.processing.api;

import io.restassured.response.Response;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.processing.api.support.Api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

class GatewayActuatorTest {
    @Test void discoveryLinks() {
        // given — management.endpoints.web.exposure.include in Gateway application.yml
        var request=given().spec(GATEWAY).accept("application/vnd.spring-boot.actuator.v3+json");
        // when
        Response response=request.when().get("/actuator");
        // then
        response.then().statusCode(200).contentType("application/vnd.spring-boot.actuator.v3+json")
                .body("_links.self.href",endsWith("/actuator"))
                .body("_links.health.href",endsWith("/actuator/health"))
                .body("_links.info.href",endsWith("/actuator/info"))
                .body("_links.metrics.href",endsWith("/actuator/metrics"))
                .body("_links.prometheus.href",endsWith("/actuator/prometheus"));
        Map<String,Object> links=response.jsonPath().getMap("_links");
        assertThat(links.keySet(),containsInAnyOrder("self","health","health-path","info","metrics","metrics-requiredMetricName","prometheus"));
    }

    @Test void healthAndComponentPaths() {
        // given — management.endpoint.health.show-details=always; component names are discovered
        var request=given().spec(GATEWAY).accept("application/vnd.spring-boot.actuator.v3+json");
        // when
        Response response=request.when().get("/actuator/health");
        // then
        response.then().statusCode(200).body("status",equalTo("UP"))
                .body("components",allOf(hasKey("ping"),hasKey("diskSpace")));
        Map<String,Object> components=response.jsonPath().getMap("components");
        for(String name:components.keySet()) {
            given().spec(GATEWAY).pathParam("component",name).when().get("/actuator/health/{component}")
                    .then().statusCode(200).body("status",oneOf("UP","UNKNOWN"));
        }
    }

    @Test void infoDocument() {
        // given — exposed info endpoint; no contributor is required in application.yml
        var request=given().spec(GATEWAY).accept("application/vnd.spring-boot.actuator.v3+json");
        // when
        Response response=request.when().get("/actuator/info");
        // then
        response.then().statusCode(200).contentType("application/vnd.spring-boot.actuator.v3+json")
                .body("$",instanceOf(Map.class));
    }

    @Test void metricNamesAndDetails() {
        // given — exposed metrics endpoint; JVM metric must be present without business traffic
        var request=given().spec(GATEWAY).accept("application/vnd.spring-boot.actuator.v3+json");
        // when
        Response response=request.when().get("/actuator/metrics");
        // then
        response.then().statusCode(200).body("names",hasItem("jvm.memory.used"))
                .body("names",everyItem(not(emptyOrNullString())));
        given().spec(GATEWAY).when().get("/actuator/metrics/jvm.memory.used").then().statusCode(200)
                .body("name",equalTo("jvm.memory.used")).body("baseUnit",equalTo("bytes"))
                .body("measurements.size()",greaterThanOrEqualTo(1))
                .body("measurements[0].statistic",equalTo("VALUE"))
                .body("measurements[0].value",notNullValue());
    }

    @Test void prometheusText() {
        // given — exposed prometheus endpoint and Micrometer JVM binder
        var request=given().spec(GATEWAY).accept("text/plain");
        // when
        Response response=request.when().get("/actuator/prometheus");
        // then
        response.then().statusCode(200).contentType("text/plain").body(containsString("# HELP "))
                .body(containsString("# TYPE ")).body(containsString("jvm_memory_used_bytes"));
    }
}
