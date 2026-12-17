package com.processing.api.support;

import static io.restassured.RestAssured.given;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.*;

/** Independent HTTP snapshot oracle. It uses no SQL, repository mocks or hidden query anchors. */
public final class QueryChecks {
    private QueryChecks() {}

    public static final ObjectMapper JSON =
            new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    public static final List<String> CARD_FACTORS =
            List.of("bin", "status", "issuerId", "startDate", "endDate", "limit", "offset");
    public static final List<String> TRANSACTIONS =
            List.of(
                    "pan",
                    "status",
                    "dateFrom",
                    "dateTo",
                    "merchantId",
                    "issuerId",
                    "mcc",
                    "declineReason",
                    "limit",
                    "offset");
    public static final List<String> CHARTS = List.of("granularity", "from", "to");

    // For each pair, verify the Cartesian product of the actual request values, including omission.
    public static void verifyPairs(List<String> fields, List<Map<String, Object>> queries) {
        for (String field : fields) {
            long expectedLevels = Set.of("merchantId", "issuerId").contains(field) ? 3 : 2;
            assertEquals(
                    expectedLevels,
                    queries.stream().map(q -> q.get(field)).distinct().count(),
                    field);
        }
        for (int i = 0; i < fields.size(); i++)
            for (int j = i + 1; j < fields.size(); j++) {
                String left = fields.get(i), right = fields.get(j);
                var pairs =
                        queries.stream()
                                .map(q -> Arrays.asList(q.get(left), q.get(right)))
                                .collect(Collectors.toSet());
                for (var a : queries)
                    for (var b : queries) {
                        var pair = Arrays.asList(a.get(left), b.get(right));
                        assertTrue(
                                pairs.contains(pair),
                                () -> "Missing pair " + left + " / " + right + ": " + pair);
                    }
            }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Response r) {
        try {
            return JSON.readValue(r.asString(), Map.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> array(Response r) {
        try {
            return JSON.readValue(r.asString(), List.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> rows(Response r, String key) {
        return (List<Map<String, Object>>) object(r).get(key);
    }

    public static long total(Response r) {
        return ((Number) object(r).get("total")).longValue();
    }

    public static Response read(RequestSpecification spec, String path, Map<String, Object> q) {
        return given().spec(spec)
                .queryParams(q)
                .when()
                .get(path)
                .then()
                .statusCode(200)
                .contentType("application/json")
                .extract()
                .response();
    }

    public static Map<String, Object> withoutPage(Map<String, Object> q) {
        var copy = new LinkedHashMap<>(q);
        copy.remove("limit");
        copy.remove("offset");
        return copy;
    }

    public static List<Map<String, Object>> all(
            RequestSpecification spec,
            String path,
            String key,
            int size,
            Map<String, Object> filters) {
        var result = new ArrayList<Map<String, Object>>();
        long expected = -1;
        do {
            var q = withoutPage(filters);
            q.put("limit", size);
            q.put("offset", result.size());
            Response r = read(spec, path, q);
            long count = total(r);
            if (expected < 0) expected = count;
            else assertEquals(expected, count, "Dataset changed while taking HTTP snapshot");
            var page = rows(r, key);
            if (result.size() < count)
                assertFalse(page.isEmpty(), "Unexpected empty page before end");
            result.addAll(page);
        } while (result.size() < expected);
        assertEquals(expected, result.size());
        assertEquals(result.size(), ids(result).size(), "Duplicate IDs across snapshot pages");
        return result;
    }

    public static Set<String> ids(List<Map<String, Object>> rows) {
        return rows.stream().map(x -> x.get("id").toString()).collect(Collectors.toSet());
    }

    public static Instant time(Map<String, Object> row, String field) {
        return Instant.parse(row.get(field).toString());
    }

    private static boolean eq(Map<String, Object> x, Map<String, Object> q, String f) {
        return !q.containsKey(f) || Objects.equals(x.get(f), q.get(f));
    }

    public static boolean cardMatches(Map<String, Object> x, Map<String, Object> q) {
        return eq(x, q, "bin")
                && eq(x, q, "status")
                && eq(x, q, "issuerId")
                && (!q.containsKey("startDate")
                        || !time(x, "createdAt")
                                .isBefore(Instant.parse(q.get("startDate").toString())))
                && (!q.containsKey("endDate")
                        || !time(x, "createdAt")
                                .isAfter(Instant.parse(q.get("endDate").toString())));
    }

    private static Set<String> words(Object s) {
        if (s == null) return Set.of();
        return Arrays.stream(
                        s.toString()
                                .toLowerCase(Locale.ROOT)
                                .replace('_', ' ')
                                .replace('-', ' ')
                                .split("[^\\p{L}\\p{N}]+"))
                .filter(x -> !x.isBlank())
                .collect(Collectors.toSet());
    }

    public static boolean txMatches(Map<String, Object> x, Map<String, Object> q) {
        for (String f : List.of("pan", "status", "merchantId", "issuerId", "mcc"))
            if (!eq(x, q, f)) return false;
        Instant t = time(x, "transmissionDateTime");
        if (q.containsKey("dateFrom")
                && t.isBefore(
                        LocalDate.parse(q.get("dateFrom").toString())
                                .atStartOfDay()
                                .toInstant(ZoneOffset.UTC))) return false;
        if (q.containsKey("dateTo")
                && !t.isBefore(
                        LocalDate.parse(q.get("dateTo").toString())
                                .plusDays(1)
                                .atStartOfDay()
                                .toInstant(ZoneOffset.UTC))) return false;
        return !q.containsKey("declineReason")
                || words(x.get("declineReason")).containsAll(words(q.get("declineReason")));
    }

    public static List<Map<String, Object>> sorted(List<Map<String, Object>> rows) {
        return rows.stream()
                .sorted(
                        Comparator.comparing((Map<String, Object> x) -> time(x, "createdAt"))
                                .reversed())
                .toList();
    }

    public static void txPage(
            List<Map<String, Object>> actual,
            List<Map<String, Object>> expected,
            int offset,
            int limit) {
        var wanted = sorted(expected).stream().skip(offset).limit(limit).toList();
        assertEquals(wanted.size(), actual.size());
        assertEquals(actual.size(), ids(actual).size());
        assertTrue(ids(expected).containsAll(ids(actual)));
        // createdAt ordering is contractual; IDs within tied timestamps have no declared
        // tie-breaker.
        assertEquals(
                wanted.stream().map(x -> time(x, "createdAt")).toList(),
                actual.stream().map(x -> time(x, "createdAt")).toList());
    }

    public static List<Map<String, Object>> csv(Response response) {
        response.then()
                .statusCode(200)
                .contentType("text/csv")
                .header("Content-Disposition", containsString("transactions.csv"));
        var records = new ArrayList<List<String>>();
        var row = new ArrayList<String>();
        var field = new StringBuilder();
        boolean quoted = false;
        String text = response.asString();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else quoted = !quoted;
            } else if (ch == ',' && !quoted) {
                row.add(field.toString());
                field.setLength(0);
            } else if ((ch == '\n' || ch == '\r') && !quoted) {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString());
                field.setLength(0);
                records.add(row);
                row = new ArrayList<>();
            } else field.append(ch);
        }
        assertFalse(quoted, "Unclosed CSV quote");
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            records.add(row);
        }
        assertFalse(records.isEmpty());
        var header = records.removeFirst();
        assertTrue(header.containsAll(List.of("id", "merchantId", "issuerId", "createdAt")));
        var data = new ArrayList<Map<String, Object>>();
        for (var values : records) {
            assertEquals(header.size(), values.size());
            var item = new LinkedHashMap<String, Object>();
            for (int j = 0; j < header.size(); j++) item.put(header.get(j), values.get(j));
            data.add(item);
        }
        return data;
    }

    public static List<Map<String, Object>> chartOracle(
            List<Map<String, Object>> source, Map<String, Object> q) {
        Instant from = Instant.parse(q.getOrDefault("from", Instant.EPOCH.toString()).toString()),
                to = Instant.parse(q.getOrDefault("to", "9999-12-31T23:59:59Z").toString());
        ChronoUnit unit =
                q.getOrDefault("granularity", "hour").equals("day")
                        ? ChronoUnit.DAYS
                        : ChronoUnit.HOURS;
        var buckets = new TreeMap<Instant, Map<String, Object>>();
        for (var x : source) {
            Instant t = time(x, "createdAt");
            if (t.isBefore(from) || !t.isBefore(to)) continue;
            var b =
                    buckets.computeIfAbsent(
                            t.truncatedTo(unit),
                            k -> {
                                var m = new LinkedHashMap<String, Object>();
                                m.put("timestamp", k);
                                m.put("total", 0L);
                                m.put("approved", 0L);
                                m.put("declined", 0L);
                                m.put("amount", BigDecimal.ZERO);
                                return m;
                            });
            b.put("total", (Long) b.get("total") + 1);
            String status = x.get("status").toString().toLowerCase(Locale.ROOT);
            b.put(status, (Long) b.get(status) + 1);
            b.put(
                    "amount",
                    ((BigDecimal) b.get("amount")).add(new BigDecimal(x.get("amount").toString())));
        }
        return new ArrayList<>(buckets.values());
    }

    public static void charts(
            List<Map<String, Object>> actual, List<Map<String, Object>> expected) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            var a = actual.get(i);
            var e = expected.get(i);
            assertEquals(e.get("timestamp"), Instant.parse(a.get("timestamp").toString()));
            for (String f : List.of("total", "approved", "declined"))
                assertEquals(((Number) e.get(f)).longValue(), ((Number) a.get(f)).longValue());
            assertEquals(
                    0,
                    ((BigDecimal) e.get("amount"))
                            .compareTo(new BigDecimal(a.get("amount").toString())));
        }
    }

    public static void evidence(String endpoint, String scenario, Map<String, Object> params) {
        try {
            System.out.println(
                    "QUERY_EVIDENCE "
                            + JSON.writeValueAsString(
                                    Map.of(
                                            "endpoint",
                                            endpoint,
                                            "scenario",
                                            scenario,
                                            "params",
                                            params)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
