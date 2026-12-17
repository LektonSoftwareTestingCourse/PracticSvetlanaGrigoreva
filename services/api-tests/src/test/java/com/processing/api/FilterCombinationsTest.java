package com.processing.api;

import static com.processing.api.support.Api.*;
import static com.processing.api.support.QueryChecks.*;

import static io.restassured.RestAssured.given;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

import com.processing.api.support.*;

import io.restassured.response.Response;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.*;

/**
 * Complete optional-filter matrices, with no fixed merchant/issuer/PAN query anchor. Sources:
 * CardCriteriaBuilderJpaRepositoryImpl, TransactionSpecification, OffsetBasedPageRequest,
 * TransactionService.getCharts/getRecent/exportCsv. All setup and snapshots use HTTP only.
 */
class FilterCombinationsTest {
    private final List<String> bins = new ArrayList<>(), pans = new ArrayList<>();
    private final Map<String, Object> cardValues = new LinkedHashMap<>(),
            txValues = new LinkedHashMap<>();
    private List<Map<String, Object>> cardSnapshot, txSnapshot;
    private String primaryBin,
            secondBin,
            otherBin,
            issuer,
            otherIssuer,
            pan,
            otherPan,
            merchant,
            otherMerchant,
            word;
    private Instant createdBase, cardMiddle;
    private LocalDate date;

    static IntStream matrixRows() {
        return IntStream.range(0, 16);
    }

    static Stream<Arguments> transactionRows() {
        return Stream.of("search", "export")
                .flatMap(e -> IntStream.range(0, 16).mapToObj(r -> Arguments.of(e, r)));
    }

    static Stream<Arguments> transactionEmptyRows() {
        return Stream.of("search", "export")
                .flatMap(e -> TRANSACTIONS.subList(0, 8).stream().map(f -> Arguments.of(e, f)));
    }

    static Stream<Arguments> cardDates() {
        return Stream.of("startDate", "endDate")
                .flatMap(
                        f ->
                                IntStream.rangeClosed(-1, 1)
                                        .mapToObj(delta -> Arguments.of(f, delta)));
    }

    static Stream<Arguments> chartDates() {
        return Stream.of("from", "to")
                .flatMap(
                        f ->
                                IntStream.rangeClosed(-1, 1)
                                        .mapToObj(delta -> Arguments.of(f, delta)));
    }

    static Stream<Arguments> transactionDates() {
        return Stream.of("search", "export")
                .flatMap(
                        e ->
                                Stream.of("lower", "upper", "both")
                                        .map(bound -> Arguments.of(e, bound)));
    }

    static Stream<Arguments> transactionStatuses() {
        return Stream.of("search", "export")
                .flatMap(e -> Stream.of("APPROVED", "DECLINED").map(s -> Arguments.of(e, s)));
    }

    static Stream<Arguments> reasons() {
        return Stream.of("search", "export")
                .flatMap(e -> IntStream.range(0, 6).mapToObj(r -> Arguments.of(e, r)));
    }

    private String newIssuer() {
        return "T"
                + UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .substring(0, 9)
                        .toUpperCase(Locale.ROOT);
    }

    private String addBin(String id) {
        String bin;
        int status;
        do {
            bin = "%06d".formatted(new Random().nextInt(600000, 999999));
            status =
                    given().spec(Api.CARDS)
                            .when()
                            .get("/api/bins/" + bin)
                            .then()
                            .statusCode(anyOf(is(200), is(404)))
                            .extract()
                            .statusCode();
        } while (status == 200);
        given().spec(Api.CARDS)
                .body(Map.of("bin", bin, "issuerId", id))
                .when()
                .post("/api/bins")
                .then()
                .statusCode(201)
                .body("issuerId", equalTo(id));
        bins.add(bin);
        return bin;
    }

    private void addCard(String bin, String state) {
        var payload = Data.card();
        payload.put("bin", bin);
        String created =
                given().spec(GATEWAY)
                        .body(payload)
                        .when()
                        .post("/api/cards")
                        .then()
                        .statusCode(201)
                        .body("bin", equalTo(bin))
                        .extract()
                        .path("pan");
        pans.add(created);
        if (!state.equals("ACTIVE"))
            given().spec(GATEWAY)
                    .body(Map.of("status", state))
                    .when()
                    .patch("/api/cards/" + created)
                    .then()
                    .statusCode(200)
                    .body("status", equalTo(state));
    }

    private void addTransaction(int index, String contrast, Instant transmission, boolean filler) {
        var tx = Data.transaction();
        tx.put("pan", pan);
        tx.put("merchantId", merchant);
        tx.put("issuerId", issuer);
        tx.put("mcc", "5411");
        tx.put("status", "DECLINED");
        tx.put("declineReason", word + " marker");
        tx.put("authCode", null);
        tx.put("amount", 100 + index);
        tx.put("transmissionDateTime", transmission.toString());
        tx.put(
                "createdAt",
                (filler
                                ? createdBase.plus(2, ChronoUnit.DAYS).plusMillis(index)
                                : createdBase.plus(index, ChronoUnit.HOURS))
                        .toString());
        switch (contrast) {
            case "before" ->
                    tx.put(
                            "transmissionDateTime",
                            date.atStartOfDay()
                                    .toInstant(ZoneOffset.UTC)
                                    .minus(1, ChronoUnit.MICROS)
                                    .toString());
            case "after" ->
                    tx.put(
                            "transmissionDateTime",
                            date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString());
            case "pan" -> tx.put("pan", otherPan);
            case "merchantId" -> tx.put("merchantId", otherMerchant);
            case "both" -> {
                tx.put("merchantId", otherMerchant);
                tx.put("issuerId", otherIssuer);
            }
            case "issuerId" -> tx.put("issuerId", otherIssuer);
            case "status" -> tx.put("status", "APPROVED");
            case "mcc" -> tx.put("mcc", "5812");
            case "declineReason" -> tx.put("declineReason", "unrelated token");
            default -> {}
        }
        if (filler) {
            tx.put("pan", Data.pan());
            tx.put("merchantId", Data.merchant());
            tx.put("issuerId", otherIssuer);
            tx.put("mcc", "5812");
            tx.put("status", "APPROVED");
            tx.put("declineReason", null);
        }
        stored(tx);
    }

    // JUnit creates a separate instance and fresh identifiers for every parameterized invocation.
    private void prepareCards(boolean exceedDefault) {
        issuer = newIssuer();
        otherIssuer = "U" + newIssuer().substring(1);
        primaryBin = addBin(issuer);
        secondBin = addBin(issuer);
        otherBin = addBin(otherIssuer);
        for (int i = 0; i < 3; i++) addCard(primaryBin, "ACTIVE");
        addCard(primaryBin, "BLOCKED");
        addCard(secondBin, "ACTIVE");
        addCard(otherBin, "INACTIVE");
        addCard(otherBin, "EXPIRED");
        if (exceedDefault) for (int i = 0; i < 5; i++) addCard(otherBin, "ACTIVE");
        cardSnapshot = all(Api.CARDS, "/api/cards", "cards", 10000, Map.of());
        var primary =
                cardSnapshot.stream()
                        .filter(
                                x ->
                                        x.get("pan").equals(pans.get(0))
                                                || x.get("pan").equals(pans.get(1))
                                                || x.get("pan").equals(pans.get(2)))
                        .sorted(Comparator.comparing(x -> time(x, "createdAt")))
                        .toList();
        assertEquals(3, primary.size());
        cardMiddle = time(primary.get(1), "createdAt");
        cardValues.put("bin", primaryBin);
        cardValues.put("status", "ACTIVE");
        cardValues.put("issuerId", issuer);
        cardValues.put("startDate", time(primary.getFirst(), "createdAt").toString());
        cardValues.put("endDate", time(primary.getLast(), "createdAt").toString());
    }

    private void prepareTransactions(boolean exceedDefault, String... contrasts) {
        issuer = newIssuer();
        otherIssuer = "U" + newIssuer().substring(1);
        pan = Data.pan();
        otherPan = Data.pan();
        merchant = Data.merchant();
        otherMerchant = "N" + Data.merchant().substring(1);
        word =
                "q"
                        + UUID.randomUUID()
                                .toString()
                                .replace("-", "")
                                .chars()
                                .mapToObj(
                                        c -> String.valueOf((char) ('a' + Character.digit(c, 16))))
                                .collect(Collectors.joining());
        date = LocalDate.now(ZoneOffset.UTC);
        Instant midnight = date.atStartOfDay().toInstant(ZoneOffset.UTC);
        createdBase = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);
        addTransaction(0, "", midnight, false);
        addTransaction(1, "", midnight.plus(12, ChronoUnit.HOURS), false);
        addTransaction(2, "", midnight.plus(1, ChronoUnit.DAYS).minus(1, ChronoUnit.MICROS), false);
        for (int i = 0; i < contrasts.length; i++)
            addTransaction(i + 3, contrasts[i], midnight.plusSeconds(1), false);
        if (exceedDefault)
            for (int i = 3 + contrasts.length; i < 51; i++)
                addTransaction(i, "", midnight.plus(10, ChronoUnit.DAYS), true);
        txSnapshot = all(LOGGER, "/api/transactions/search", "transactions", 500, Map.of());
        txValues.put("pan", pan);
        txValues.put("status", "DECLINED");
        txValues.put("dateFrom", date.toString());
        txValues.put("dateTo", date.toString());
        txValues.put("merchantId", merchant);
        txValues.put("issuerId", issuer);
        txValues.put("mcc", "5411");
        txValues.put("declineReason", word);
    }

    @AfterEach
    void removeOwnCards() {
        for (String x : pans)
            given().spec(GATEWAY).when().delete("/api/cards/" + x).then().statusCode(204);
        for (String x : bins)
            given().spec(Api.CARDS).when().delete("/api/bins/" + x).then().statusCode(204);
    }

    private Map<String, Object> combination(
            int row, List<String> fields, Map<String, Object> values, int maximum) {

        // The two low bits select merchant, the high bits select issuer.
        // Each remaining parity mask mixes both groups so it varies independently of either ID.
        int[] masks = {5, 6, 7, 9, 10, 11, 13, 14};
        int column = 0;
        var q = new LinkedHashMap<String, Object>();
        for (String name : fields) {
            if (name.equals("merchantId") || name.equals("issuerId")) {
                boolean isMerchant = name.equals("merchantId");
                int choice = isMerchant ? row & 3 : row >> 2;
                if (choice != 0)
                    q.put(
                            name,
                            choice == 2
                                    ? (isMerchant ? otherMerchant : otherIssuer)
                                    : values.get(name));
                continue;
            }
            int bit = Integer.bitCount(row & masks[column++]) % 2;
            switch (name) {
                case "limit" -> q.put(name, bit == 0 ? 1 : maximum);
                case "offset" -> q.put(name, bit);
                default -> {
                    if (bit == 1) q.put(name, values.get(name));
                }
            }
        }
        return q;
    }

    private Map<String, Object> chartQuery(int row) {
        var q = new LinkedHashMap<String, Object>();
        q.put("granularity", (row & 1) == 0 ? "hour" : "day");
        if ((row & 2) != 0) q.put("from", createdBase.toString());
        if ((row & 4) != 0) q.put("to", createdBase.plus(4, ChronoUnit.HOURS).toString());
        return q;
    }

    private void checkCards(Response r, Map<String, Object> q, String scenario) {
        var expected = cardSnapshot.stream().filter(x -> cardMatches(x, q)).toList();
        var full = all(GATEWAY, "/api/cards", "cards", 10000, withoutPage(q));
        assertEquals(ids(expected), ids(full), "Card filter changed the wrong records");
        r.then().statusCode(200).contentType("application/json");
        int limit = ((Number) q.getOrDefault("limit", 10)).intValue(),
                offset = ((Number) q.getOrDefault("offset", 0)).intValue();
        assertEquals(expected.size(), total(r));
        var page = rows(r, "cards");
        assertEquals(Math.min(limit, Math.max(0, expected.size() - offset)), page.size());
        assertEquals(page.size(), ids(page).size());
        assertTrue(ids(expected).containsAll(ids(page)));
        // CMS declares no ordering. Check membership/cardinality and distinct adjacent unit pages
        // instead of inventing a sort.
        if (limit == 1 && expected.size() > 1 && offset < 2) {
            var unit = withoutPage(q);
            unit.put("limit", 1);
            unit.put("offset", 1 - offset);
            var other = rows(read(GATEWAY, "/api/cards", unit), "cards");
            assertTrue(Collections.disjoint(ids(page), ids(other)), "Offset was ignored");
        }
        evidence("/api/cards", scenario, q);
    }

    private void checkTransactions(
            Response response, String endpoint, Map<String, Object> q, String scenario) {
        var expected = txSnapshot.stream().filter(x -> txMatches(x, q)).toList();
        String path = "/api/transactions/" + endpoint;
        if (endpoint.equals("search")) {
            Response r =
                    response.then()
                            .statusCode(200)
                            .contentType("application/json")
                            .extract()
                            .response();
            assertEquals(expected.size(), total(r));
            txPage(
                    rows(r, "transactions"),
                    expected,
                    ((Number) q.getOrDefault("offset", 0)).intValue(),
                    ((Number) q.getOrDefault("limit", 50)).intValue());
        } else {
            var actual = csv(response);
            txPage(actual, expected, 0, 50000);
            if (expected.size() <= 50000) assertEquals(ids(expected), ids(actual));
        }
        evidence(path, scenario, q);
    }

    private void checkCharts(Response response, Map<String, Object> q, String scenario) {
        response.then().statusCode(200).contentType("application/json");
        charts(array(response), chartOracle(txSnapshot, q));
        evidence("/api/dashboard/charts", scenario, q);
    }

    private static String path(String endpoint) {
        return switch (endpoint) {
            case "cards" -> "/api/cards";
            case "recent", "charts" -> "/api/dashboard/" + endpoint;
            case "search", "export" -> "/api/transactions/" + endpoint;
            default -> throw new IllegalArgumentException(endpoint);
        };
    }

    private Response fetch(String endpoint, Map<String, Object> q) {
        var request = given().spec(GATEWAY).queryParams(q);
        if (endpoint.equals("export")) request.accept("text/csv");
        return request.when().get(path(endpoint));
    }

    private void checkPage(
            Response response, String endpoint, Map<String, Object> q, String scenario) {
        switch (endpoint) {
            case "cards" -> checkCards(response, q, scenario);
            case "charts" -> checkCharts(response, q, scenario);
            case "recent" -> {
                response.then().statusCode(200).contentType("application/json");
                txPage(
                        array(response),
                        txSnapshot,
                        0,
                        ((Number) q.getOrDefault("limit", 20)).intValue());
                evidence(path(endpoint), scenario, q);
            }
            default -> checkTransactions(response, endpoint, q, scenario);
        }
    }

    @ParameterizedTest
    @MethodSource("matrixRows")
    void allCardFactorsVary(int row) {
        // given - all five filters and both pagination parameters vary; no fixed issuer/PAN/BIN
        // anchor
        prepareCards(false);
        verifyPairs(
                CARD_FACTORS,
                matrixRows()
                        .mapToObj(r -> combination(r, CARD_FACTORS, cardValues, 10000))
                        .toList());
        var q = combination(row, CARD_FACTORS, cardValues, 10000);

        // when
        Response response = fetch("cards", q);

        // then
        checkPage(response, "cards", q, "cards-pairwise-" + row);
    }

    @ParameterizedTest
    @MethodSource("transactionRows")
    void allTransactionFactorsVary(String endpoint, int row) {
        // given - merchantId AND issuerId participate as independent optional factors; same filters
        // apply to CSV
        prepareTransactions(
                false,
                "pan",
                "merchantId",
                "issuerId",
                "both",
                "status",
                "mcc",
                "declineReason",
                "before",
                "after");
        verifyPairs(
                TRANSACTIONS,
                matrixRows().mapToObj(r -> combination(r, TRANSACTIONS, txValues, 500)).toList());
        var q = combination(row, TRANSACTIONS, txValues, 500);

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, endpoint + "-pairwise-" + row);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7})
    void allChartFactorsVary(int row) {
        // given - full Cartesian product: hour/day x absent/present from x absent/present to
        prepareTransactions(false, "status", "mcc");
        verifyPairs(CHARTS, IntStream.range(0, 8).mapToObj(this::chartQuery).toList());
        var q = chartQuery(row);

        // when
        Response response = fetch("charts", q);

        // then
        checkPage(response, "charts", q, "charts-combination-" + row);
    }

    @ParameterizedTest
    @CsvSource({
        "search,0,0",
        "search,0,1",
        "search,1,0",
        "search,1,1",
        "export,0,0",
        "export,0,1",
        "export,1,0",
        "export,1,1"
    })
    void distinctMerchantsAndIssuers(String endpoint, int m, int i) {
        // given - all four ID combinations have matching rows, including the two crossed pairs
        prepareTransactions(false, "merchantId", "issuerId", "both");
        Map<String, Object> q =
                Map.of(
                        "merchantId",
                        m == 0 ? merchant : otherMerchant,
                        "issuerId",
                        i == 0 ? issuer : otherIssuer);

        // when
        Response response = fetch(endpoint, q);

        // then
        assertTrue(txSnapshot.stream().anyMatch(x -> txMatches(x, q)));
        checkPage(response, endpoint, q, "id-pair-" + m + "-" + i);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void distinctCardIssuers(int i) {
        // given - a different number of cards was created under each issuer
        prepareCards(false);
        Map<String, Object> q = Map.of("issuerId", i == 0 ? issuer : otherIssuer);

        // when
        Response response = fetch("cards", q);

        // then
        assertEquals(i == 0 ? 5 : 2, cardSnapshot.stream().filter(x -> cardMatches(x, q)).count());
        checkPage(response, "cards", q, "issuer-" + i);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bin", "status", "issuerId", "startDate", "endDate"})
    void emptyCardSelection(String field) {
        // given - isolate own group only for the negative case; combinations above have no hidden
        // anchor
        prepareCards(false);
        var q = new LinkedHashMap<>(cardValues);
        q.remove("startDate");
        q.remove("endDate");
        q.put(
                field,
                switch (field) {
                    case "bin" -> otherBin;
                    case "issuerId" -> otherIssuer;
                    case "status" -> "EXPIRED";
                    case "startDate" -> Instant.now().plus(1, ChronoUnit.DAYS).toString();
                    default -> "2000-01-01T00:00:00Z";
                });

        // when
        Response response = fetch("cards", q);

        // then
        assertTrue(cardSnapshot.stream().noneMatch(x -> cardMatches(x, q)));
        checkPage(response, "cards", q, "empty-" + field);
    }

    @ParameterizedTest
    @MethodSource("transactionEmptyRows")
    void emptyTransactionSelection(String endpoint, String field) {
        // given - every filter has a valid value that excludes own records
        prepareTransactions(false, "pan");
        var q = new LinkedHashMap<>(txValues);
        switch (field) {
            case "pan" -> q.put(field, Data.pan());
            case "status" -> {
                q.put("pan", otherPan);
                q.put(field, "APPROVED");
            }
            case "merchantId" -> q.put(field, Data.merchant());
            case "issuerId" -> q.put(field, newIssuer());
            case "mcc" -> q.put(field, "9999");
            case "declineReason" -> q.put(field, "absent" + word);
            case "dateFrom" -> {
                q.put(field, date.plusDays(2).toString());
                q.remove("dateTo");
            }
            case "dateTo" -> {
                q.put(field, date.minusDays(2).toString());
                q.remove("dateFrom");
            }
            default -> throw new IllegalArgumentException(field);
        }

        // when
        Response response = fetch(endpoint, q);

        // then
        assertTrue(txSnapshot.stream().noneMatch(x -> txMatches(x, q)));
        checkPage(response, endpoint, q, "empty-" + field);
    }

    @ParameterizedTest
    @MethodSource("cardDates")
    void inclusiveCardDateBoundary(String field, int delta) {
        // given - CMS uses >= startDate and <= endDate with stored microsecond precision
        prepareCards(false);
        var q =
                new LinkedHashMap<String, Object>(
                        Map.of(
                                "bin",
                                primaryBin,
                                "issuerId",
                                issuer,
                                "status",
                                "ACTIVE",
                                field,
                                cardMiddle.plus(delta, ChronoUnit.MICROS).toString()));

        // when
        Response response = fetch("cards", q);

        // then
        checkPage(response, "cards", q, "inclusive-" + field + "-" + delta);
    }

    @ParameterizedTest
    @MethodSource("transactionDates")
    void utcTransactionDateBoundaries(String endpoint, String bound) {
        // given - rows at midnight, next midnight minus 1us, and exactly next midnight
        prepareTransactions(false, "before", "after");
        var q = new LinkedHashMap<>(txValues);
        if (bound.equals("lower")) q.remove("dateTo");
        if (bound.equals("upper")) q.remove("dateFrom");

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, "UTC-date-" + bound);
    }

    @ParameterizedTest
    @MethodSource("chartDates")
    void chartHalfOpenBoundary(String field, int delta) {
        // given - aggregation range [from,to), including the exact createdAt boundary
        prepareTransactions(false);
        var q =
                new LinkedHashMap<String, Object>(
                        Map.of(
                                "granularity",
                                "hour",
                                field,
                                createdBase.plus(delta, ChronoUnit.MICROS).toString()));

        // when
        Response response = fetch("charts", q);

        // then
        checkPage(response, "charts", q, "half-open-" + field + "-" + delta);
    }

    @ParameterizedTest
    @ValueSource(strings = {"hour", "day"})
    void emptyChartSelection(String granularity) {
        // given - a one-day range strictly before the first stored record
        prepareTransactions(false);
        var first =
                txSnapshot.stream()
                        .map(x -> time(x, "createdAt"))
                        .min(Comparator.naturalOrder())
                        .orElseThrow();
        Map<String, Object> q =
                Map.of(
                        "granularity",
                        granularity,
                        "from",
                        first.minus(1, ChronoUnit.DAYS).toString(),
                        "to",
                        first.toString());

        // when
        Response response = fetch("charts", q);

        // then
        assertTrue(chartOracle(txSnapshot, q).isEmpty());
        checkPage(response, "charts", q, "empty-" + granularity);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cards", "search", "export", "charts"})
    void invertedRanges(String endpoint) {
        // given - CMS has no range validator; Logger's class-level validator loses its message
        // (D04)
        if (endpoint.equals("cards")) prepareCards(false);
        Map<String, Object> q =
                endpoint.equals("cards")
                        ? Map.of(
                                "startDate",
                                "2026-12-02T00:00:00Z",
                                "endDate",
                                "2026-12-01T00:00:00Z")
                        : endpoint.equals("charts")
                                ? Map.of(
                                        "from",
                                        "2026-12-02T00:00:00Z",
                                        "to",
                                        "2026-12-01T00:00:00Z")
                                : Map.of("dateFrom", "2026-12-02", "dateTo", "2026-12-01");

        // when
        Response response = given().spec(GATEWAY).queryParams(q).when().get(path(endpoint));

        // then
        if (endpoint.equals("cards")) {
            assertTrue(cardSnapshot.stream().noneMatch(x -> cardMatches(x, q)));
            checkCards(response, q, "inverted-range");
        } else {
            response.then()
                    .statusCode(400)
                    .body("serviceName", equalTo("transaction-logger"))
                    .body("error", equalTo("Validation error"))
                    .body("message", equalTo(""));
            evidence(path(endpoint), "inverted-range", q);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"cards", "search", "export"})
    void offsetBeyondLastPage(String endpoint) {
        // given - total remains the number before pagination; CSV deliberately ignores limit and
        // offset
        if (endpoint.equals("cards")) prepareCards(false);
        else prepareTransactions(false);
        var q = new LinkedHashMap<>(endpoint.equals("cards") ? cardValues : txValues);
        q.put("limit", 1);
        int count =
                (int)
                        (endpoint.equals("cards")
                                ? cardSnapshot.stream().filter(x -> cardMatches(x, q)).count()
                                : txSnapshot.stream().filter(x -> txMatches(x, q)).count());
        q.put("offset", count);

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, "offset-at-total");
    }

    @ParameterizedTest
    @ValueSource(strings = {"cards", "search", "export", "recent", "charts"})
    void defaultParameters(String endpoint) {
        // given - no query filters or pagination; own dataset exceeds defaults 10/20/50
        if (endpoint.equals("cards")) prepareCards(true);
        else prepareTransactions(true, "status");
        Map<String, Object> q = Map.of();

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, "defaults");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "INACTIVE", "BLOCKED", "EXPIRED"})
    void eachCardStatus(String status) {
        // given - every allowed enum value exercises the real predicate without an issuer/BIN
        // anchor
        prepareCards(false);
        Map<String, Object> q = Map.of("status", status, "limit", 10000);

        // when
        Response response = fetch("cards", q);

        // then
        checkPage(response, "cards", q, "status-" + status);
    }

    @ParameterizedTest
    @MethodSource("transactionStatuses")
    void eachTransactionStatus(String endpoint, String status) {
        // given - both values of the status predicate
        prepareTransactions(false, "status");
        Map<String, Object> q = Map.of("status", status, "limit", 500);

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, "status-" + status);
    }

    @ParameterizedTest
    @MethodSource("reasons")
    void fullTextClasses(String endpoint, int variant) {
        // given - simple FTS normalizes case, underscore and hyphen; empty/blank means no predicate
        prepareTransactions(false, "declineReason");
        String value =
                switch (variant) {
                    case 0 -> word.toUpperCase(Locale.ROOT);
                    case 1 -> word + " marker";
                    case 2 -> word + "-marker";
                    case 3 -> word + "_marker";
                    case 4 -> "";
                    default -> " ";
                };
        Map<String, Object> q = Map.of("declineReason", value, "limit", 500);

        // when
        Response response = fetch(endpoint, q);

        // then
        checkPage(response, endpoint, q, "full-text-" + variant);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20, 500})
    void recentPageBoundaries(int limit) {
        // given - recent has one parameter, with no filter combinations; ordering is createdAt DESC
        prepareTransactions(true, "status");
        Map<String, Object> q = Map.of("limit", limit);

        // when
        Response response = fetch("recent", q);

        // then
        checkPage(response, "recent", q, "limit-" + limit);
    }
}
