package com.processing.apifixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.*;

/** Test-only launcher. Production controllers/advice run unchanged in a separate JVM.
 * Faults are raised at an application-service/repository boundary, never returned
 * as canned HTTP status responses. SQL and AMQP are not test clients here.
 */
public final class FaultFixtureLauncher {
    private record Fault(String mode,String bean,String method,Object value) { }
    private static final AtomicReference<Fault> FAULT=new AtomicReference<>(new Fault("none","*","*",null));
    private static final AtomicInteger MATCHED_CALLS=new AtomicInteger();
    private static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules();
    private static volatile ConfigurableApplicationContext context;
    private static final String PREFIX="Injected HTTP contract dependency failure";

    public static void main(String[] args) throws Exception {
        if(args.length==0) throw new IllegalArgumentException("Production application class is required");
        HttpServer control=HttpServer.create(new InetSocketAddress("127.0.0.1",Integer.getInteger("fixture.controlPort")),0);
        control.setExecutor(Executors.newCachedThreadPool());
        control.createContext("/fault",exchange->{
            try {
                if(exchange.getRequestMethod().equals("POST")) {
                    @SuppressWarnings("unchecked") Map<String,Object> value=JSON.readValue(exchange.getRequestBody(),Map.class);
                    String mode=(String)value.getOrDefault("mode","none");
                    if(!Set.of("none","runtime","data-access","external","resource-access","rest-client","illegal-state",
                            "http-400","http-404","http-413","snapshot","sequence").contains(mode)) throw new IllegalArgumentException("Unknown mode");
                    MATCHED_CALLS.set(0);
                    FAULT.set(new Fault(mode,(String)value.getOrDefault("bean","*"),(String)value.getOrDefault("method","*"),value.get("value")));
                }
                Fault f=FAULT.get();
                byte[] body=JSON.writeValueAsBytes(Map.of("ready",context!=null&&context.isActive(),"mode",f.mode(),"bean",f.bean(),"method",f.method(),"matchedCalls",MATCHED_CALLS.get()));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,body.length);
                try(var out=exchange.getResponseBody()) {out.write(body);}
            } catch(Exception e) {
                byte[] body=JSON.writeValueAsBytes(Map.of("error",e.toString()));
                exchange.sendResponseHeaders(400,body.length);
                try(var out=exchange.getResponseBody()) {out.write(body);}
            }
        });
        control.start();
        Runtime.getRuntime().addShutdownHook(new Thread(()->control.stop(0)));
        Class<?> application=Class.forName(args[0]);
        SpringApplication boot=new SpringApplication(application,FixtureConfiguration.class);
        context=boot.run(Arrays.copyOfRange(args,1,args.length));
    }

    @Configuration(proxyBeanMethods=false)
    public static class FixtureConfiguration {
        @Bean static BeanFactoryPostProcessor disableBackgroundJobsInFixture() {
            return factory->{
                String name="org.springframework.context.annotation.internalScheduledAnnotationProcessor";
                if(factory.containsBeanDefinition(name)) ((BeanDefinitionRegistry)factory).removeBeanDefinition(name);
            };
        }
        @Bean static BeanPostProcessor dependencyFaults() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean,String beanName) {
                    String type=AopUtils.getTargetClass(bean).getName();
                    boolean service=type.startsWith("com.processing.") && (type.contains(".service.")||type.contains(".services.")||type.contains(".client.")
                            || AopUtils.getTargetClass(bean).isAnnotationPresent(org.springframework.stereotype.Service.class));
                    boolean repository=Set.of("transactionRepository","limitUsageRepository").contains(beanName);
                    // The isolated Gateway can enter drain mode without closing the HTTP listener.
                    boolean shutdownState=type.equals("com.processing.gateway.shutdown.GracefulShutdownState");
                    if(!service&&!repository&&!shutdownState) return bean;
                    MethodInterceptor interceptor=call->{
                        Fault f=FAULT.get();
                        if(shutdownState && !f.bean().equals(beanName)) return call.proceed();
                        if(!f.mode().equals("none") && (f.bean().equals("*")||f.bean().equals(beanName))
                                && (f.method().equals("*")||f.method().equals(call.getMethod().getName()))
                                && call.getMethod().getDeclaringClass()!=Object.class) {
                            int invocation=MATCHED_CALLS.getAndIncrement();
                            if(f.mode().equals("sequence")) {
                                var sequence=(List<?>)f.value();
                                if(invocation>=sequence.size()) throw new IllegalStateException("Fault sequence exhausted");
                                throw failure(sequence.get(invocation).toString());
                            }
                            if(f.mode().equals("snapshot")) {
                                Object value=f.value();
                                if(f.method().equals("*") && value instanceof Map<?,?> values) {
                                    if(!values.containsKey(call.getMethod().getName())) return call.proceed();
                                    value=values.get(call.getMethod().getName());
                                }
                                if(call.getMethod().getReturnType()==void.class) return null;
                                return JSON.convertValue(value,JSON.getTypeFactory().constructType(call.getMethod().getGenericReturnType()));
                            }
                            throw failure(f.mode());
                        }
                        return call.proceed();
                    };
                    if(bean instanceof Advised advised) {advised.addAdvice(0,interceptor);return bean;}
                    ProxyFactory proxy=new ProxyFactory(bean);
                    proxy.setProxyTargetClass(true);proxy.addAdvice(interceptor);
                    return proxy.getProxy(bean.getClass().getClassLoader());
                }
            };
        }
    }

    private static Throwable failure(String mode) throws Exception {
        return switch(mode) {
            case "runtime" -> new UnsupportedOperationException(PREFIX);
            case "data-access" -> (Throwable)Class.forName("org.springframework.dao.DataAccessResourceFailureException")
                    .getConstructor(String.class).newInstance(PREFIX);
            case "duplicate-key" -> (Throwable)Class.forName("org.springframework.dao.DuplicateKeyException")
                    .getConstructor(String.class).newInstance(PREFIX);
            case "constraint-violation" -> (Throwable)Class.forName("org.hibernate.exception.ConstraintViolationException")
                    .getConstructor(String.class,java.sql.SQLException.class,String.class)
                    .newInstance(PREFIX,new java.sql.SQLException(PREFIX),"fixture_limit_usage_key");
            case "resource-access" -> new ResourceAccessException(PREFIX);
            case "rest-client" -> new RestClientException(PREFIX);
            case "illegal-state" -> new IllegalStateException(PREFIX);
            case "external" -> (Throwable)Class.forName("com.processing.merchantacquirer.exception.ExternalServiceException")
                    .getConstructor(String.class,String.class,String.class).newInstance("API Gateway",PREFIX,"1000");
            default -> new HttpClientErrorException(HttpStatusCode.valueOf(Integer.parseInt(mode.substring(5))),PREFIX);
        };
    }
}
