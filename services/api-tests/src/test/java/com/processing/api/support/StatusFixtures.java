package com.processing.api.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

public final class StatusFixtures {
    private StatusFixtures() { }
    public static final List<String> SERVICES=List.of("gateway","card-management","authorization","transaction-logger",
            "terminal-simulator","merchant-acquirer","switch");
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Map<String,RequestSpecification> HTTP=new HashMap<>(),CONTROL=new HashMap<>();
    // Only services whose dependency was changed need a reset between sequential HTTP cases.
    private static final Set<String> changed = new LinkedHashSet<>();
    static {
        for(String service:SERVICES) {
            HTTP.put(service,spec(System.getProperty("fixture."+service)));
            CONTROL.put(service,spec(System.getProperty("fixture.control."+service)));
        }
    }
    private static RequestSpecification spec(String url) {
        if(url==null) throw new IllegalArgumentException("Missing fixture URL");
        return new RequestSpecBuilder().setBaseUri(url).setContentType(ContentType.JSON).setAccept(ContentType.JSON).build();
    }
    public static RequestSpecification http(String service) { return HTTP.get(service); }
    public static void fault(String service,String mode) { fault(service,mode,"*","*"); }
    public static void fault(String service,String mode,String bean,String method) {
        if(!mode.equals("none")) changed.add(service);
        given().spec(CONTROL.get(service)).body(Map.of("mode",mode,"bean",bean,"method",method))
                .when().post("/fault").then().statusCode(200).body("ready",equalTo(true)).body("mode",equalTo(mode));
    }
    public static void sequence(String service,String bean,String method,String... modes) {
        changed.add(service);
        given().spec(CONTROL.get(service)).body(Map.of("mode","sequence","bean",bean,"method",method,"value",List.of(modes)))
                .when().post("/fault").then().statusCode(200).body("ready",equalTo(true));
    }
    public static void matchedCalls(String service,int expected) {
        given().spec(CONTROL.get(service)).when().get("/fault").then().statusCode(200)
                .body("matchedCalls",equalTo(expected));
    }
    public static void snapshot(String service,String bean,String method,Object value) {
        changed.add(service);
        var config=new LinkedHashMap<String,Object>();
        config.put("mode","snapshot");config.put("bean",bean);config.put("method",method);config.put("value",value);
        given().spec(CONTROL.get(service)).body(config)
                .when().post("/fault").then().statusCode(200).body("ready",equalTo(true)).body("mode",equalTo("snapshot"));
    }
    public static void reset() {
        for (String service : changed) fault(service,"none");
        changed.clear();
    }

    public static Object body(String kind) {
        return switch(kind) {
            case "card" -> Data.card();
            case "patch" -> Map.of("status","BLOCKED");
            case "generate" -> Map.of("count",1,"bins",List.of("400000"));
            case "bulk" -> Map.of("pans",List.of(Data.pan()),"status","BLOCKED");
            case "reserve" -> Map.of("amount",100,"rrn",Data.rrn());
            case "rollback" -> Map.of("pan",Data.pan(),"amount",100,"rrn",Data.rrn());
            case "bin" -> Map.of("bin","400000","issuerId","APITEST");
            case "auth" -> Data.auth(Data.pan());
            case "log" -> Data.transaction();
            case "terminal" -> Map.of("count",1,"scenario","normal","tps",1);
            case "continuous" -> Map.of("tps",1,"transactionType","NORMAL");
            case "merchant" -> Map.of("count",1,"scenario","grocery","tps",1);
            case "fee" -> Data.auth(Data.pan());
            default -> null;
        };
    }
    public static Response request(String service,String method,String path,String kind) {
        var request=given().spec(http(service));
        String pan=Data.pan();
        Object body=body(kind);
        if(path.contains("{pan}") && kind.equals("rollback")) body=Map.of("pan",pan,"amount",100,"rrn",Data.rrn());
        if(body!=null) request.body(body);
        return request.when().request(method,path.replace("{pan}",pan).replace("{bin}","400000"));
    }
    public static void record(String service,String method,String path,int status,String scenario) {
        try {
            System.out.println("HTTP_STATUS_EVIDENCE "+JSON.writeValueAsString(Map.of("service",service,"method",method,
                    "path",path,"status",status,"scenario",scenario)));
        } catch(Exception e) {throw new IllegalStateException(e);}
    }
}
