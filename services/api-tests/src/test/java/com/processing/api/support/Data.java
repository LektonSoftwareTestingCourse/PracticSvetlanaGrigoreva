package com.processing.api.support;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class Data {
    private Data() { }
    private static final AtomicInteger STAN = new AtomicInteger(new Random().nextInt(800000));
    public static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    public static String stan() { return "%06d".formatted(STAN.getAndIncrement() % 1000000); }
    public static String rrn() { return "%012d".formatted(new Random().nextLong(1000000000000L)); }
    public static String merchant() { return "M"+UUID.randomUUID().toString().replace("-", "").substring(0,14); }
    public static String pan() { return "400000"+"%010d".formatted(new Random().nextLong(10000000000L)); }
    public static Map<String,Object> card() {
        return new LinkedHashMap<>(Map.of("bin", "400000", "cardholderName", "API TEST",
                "currencyCode", "643", "dailyLimit", 100000, "monthlyLimit", 1000000, "initialBalance", 1000000));
    }
    public static Map<String,Object> auth(String pan) {
        Map<String,Object> m = new LinkedHashMap<>();
        m.put("mti", "0100"); m.put("stan", stan()); m.put("pan", pan);
        m.put("processingCode", "000000"); m.put("amount", 100); m.put("currencyCode", "643");
        m.put("transmissionDateTime", Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).toString()); m.put("terminalId", "TERM0001");
        m.put("terminalType", "POS"); m.put("merchantId", merchant()); m.put("mcc", "5411");
        m.put("acquirerId", "ACQ001"); m.put("issuerId", "ISS001");
        return m;
    }
    public static Map<String,Object> transaction() {
        Map<String,Object> m = auth(pan());
        m.put("id", UUID.randomUUID().toString()); m.put("rrn", rrn()); m.put("authCode", "AB1234");
        m.put("status", "APPROVED"); m.put("declineReason", null); m.put("acquiringFee", 0);
        m.put("processingTimeMs", 1); m.put("createdAt", m.get("transmissionDateTime"));
        return m;
    }
}
