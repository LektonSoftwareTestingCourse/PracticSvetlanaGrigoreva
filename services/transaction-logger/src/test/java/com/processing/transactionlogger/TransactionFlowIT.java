package com.processing.transactionlogger;

import com.fasterxml.jackson.databind.JsonNode;
import com.processing.common.dto.authorization.AuthorizationRequest;
import com.processing.common.dto.authorization.AuthorizationResponse;
import com.processing.common.dto.transactionlogger.TransactionRequest;
import com.processing.common.dto.transactionlogger.TransactionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.processing.transactionlogger.config.RabbitMQConfig.*;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
class TransactionFlowIT {
    private static final Network NETWORK = Network.newNetwork();
    private static final BigDecimal AMOUNT = BigDecimal.valueOf(1200);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withNetwork(NETWORK).withNetworkAliases("postgres");

    @Container
    static final GenericContainer<?> RABBIT = new GenericContainer<>("rabbitmq:3.13-management")
            .withNetwork(NETWORK).withNetworkAliases("rabbit")
            .withEnv("RABBITMQ_DEFAULT_USER", "smp")
            .withEnv("RABBITMQ_DEFAULT_PASS", "smp")
            .withExposedPorts(5672)
            .waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1));

    @Container
    static final GenericContainer<?> WIREMOCK = new GenericContainer<>("wiremock/wiremock:3.13.1")
            .withNetwork(NETWORK).withNetworkAliases("wiremock")
            .withCopyFileToContainer(MountableFile.forClasspathResource("wiremock/mappings.json"),
                    "/home/wiremock/mappings/services.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/__admin/mappings"));

    @Container
    static final GenericContainer<?> CARDS = service("card-management").dependsOn(POSTGRES, RABBIT);

    @Container
    static final GenericContainer<?> AUTH = service("authorization").dependsOn(CARDS, WIREMOCK)
            .withEnv("CARD_MGMT_URL", "http://card-management:8080")
            .withEnv("BIN_LOOKUP_URL", "http://wiremock:8080");

    @Container
    static final GenericContainer<?> LOGGER = service("transaction-logger").dependsOn(CARDS)
            .withEnv("SPRING_AMQP_DESERIALIZATION_TRUST_ALL", "true");

    @Container
    static final GenericContainer<?> SWITCH = service("switch").dependsOn(AUTH, LOGGER)
            .withEnv("AUTH_URL", "http://authorization:8080")
            .withEnv("MERCHANT_URL", "http://wiremock:8080")
            .withEnv("LOGGER_URL", "http://transaction-logger:8080");

    private static GenericContainer<?> service(String name) {
        String jar = "../" + name + "/target/" + name + "-" + System.getProperty("service.version") + ".jar";
        return new GenericContainer<>("eclipse-temurin:21-jre-alpine")
                .withNetwork(NETWORK).withNetworkAliases(name)
                .withCopyFileToContainer(MountableFile.forHostPath(jar), "/app.jar")
                .withCommand("java", "-jar", "/app.jar")
                .withEnv("SERVER_PORT", "8080")
                .withEnv("POSTGRES_HOST", "postgres")
                .withEnv("POSTGRES_DB", POSTGRES.getDatabaseName())
                .withEnv("POSTGRES_USER", POSTGRES.getUsername())
                .withEnv("POSTGRES_PASSWORD", POSTGRES.getPassword())
                .withEnv("SPRING_RABBITMQ_HOST", "rabbit")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/actuator/health"));
    }

    private final String stan = String.valueOf(ThreadLocalRandom.current().nextInt(100000, 1000000));
    private final JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    private final CachingConnectionFactory connection = new CachingConnectionFactory(
            RABBIT.getHost(), RABBIT.getMappedPort(5672));
    private final RabbitAdmin admin = new RabbitAdmin(connection);
    private final RabbitTemplate rabbit = new RabbitTemplate(connection);

    @BeforeEach
    void clean() {
        connection.setUsername("smp");
        connection.setPassword("smp");
        db.execute("TRUNCATE transactions, limit_usage, cards, reservations, outbox_event RESTART IDENTITY CASCADE");
        client(WIREMOCK).delete().uri("/__admin/requests").retrieve().toBodilessEntity();
        admin.purgeQueue(QUEUE);
        admin.purgeQueue(DLQ_QUEUE);
        admin.purgeQueue("card-notifications");
        admin.purgeQueue("card-notifications-dlq");
    }

    @AfterEach
    void disconnect() {
        connection.destroy();
    }

    @Test
    void shouldApproveAndPersistTransaction() {
        db.queryForObject("SELECT setval('rrn_seq', ?, false)", Long.class,
                ThreadLocalRandom.current().nextLong(100000));
        JsonNode card = client(CARDS).post().uri("/api/cards")
                .body(Map.of("bin", "400000", "cardholderName", "IVAN IVANOV", "currencyCode", "643",
                        "dailyLimit", 10000, "monthlyLimit", 50000, "initialBalance", 25000))
                .retrieve().body(JsonNode.class);
        String pan = card.required("pan").asText();
        AuthorizationRequest request = new AuthorizationRequest("0100", stan, pan, "000000", AMOUNT,
                "643", Instant.now(), "TERM0001", "POS", "MERCH0000000001", "5411", "ACQ001", "ISS001");

        // Switch forwards /route to Authorization's /authorize, which assigns the RRN.
        AuthorizationResponse response = client(SWITCH).post().uri("/api/internal/route")
                .body(request).retrieve().body(AuthorizationResponse.class);

        assertThat(response.status()).as("Switch response %s", response).isEqualTo("APPROVED");
        assertThat(response.stan()).isEqualTo(stan);
        String rrn = response.rrn();
        assertThat(rrn).matches("[0-9]{12}");
        assertLogged(rrn, pan);
        assertThat(db.queryForObject("SELECT count(*) FROM limit_usage WHERE pan = ? "
                + "AND daily_amount = ? AND monthly_amount = ?", Integer.class, pan, AMOUNT, AMOUNT)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM reservations WHERE pan = ? AND rrn = ? "
                + "AND status = 'RESERVED' AND reservation_amount = ?", Integer.class, pan, rrn, AMOUNT)).isOne();
        assertThat(db.queryForObject("SELECT acquiring_fee FROM transactions WHERE rrn = ?",
                BigDecimal.class, rrn)).isEqualByComparingTo("5");
        JsonNode calls = client(WIREMOCK).post().uri("/__admin/requests/count")
                .body(Map.of("method", "GET", "url", "/api/bin/400000")).retrieve().body(JsonNode.class);
        assertThat(calls.required("count").asInt()).isOne();
    }

    @Test
    void shouldDeadLetterMalformedJsonAndProcessNextMessage() {
        byte[] broken = "{broken".getBytes(StandardCharsets.UTF_8);
        rabbit.send(EXCHANGE, ROUTING_KEY, MessageBuilder.withBody(broken).setContentType("application/json").build());

        await().atMost(5, SECONDS).pollInterval(100, MILLISECONDS).untilAsserted(() ->
                assertThat(admin.getQueueInfo(DLQ_QUEUE).getMessageCount()).isOne());
        Message rejected = rabbit.receive(DLQ_QUEUE);
        assertThat(rejected.getBody()).isEqualTo(broken);
        var death = rejected.getMessageProperties().getXDeathHeader().getFirst();
        assertThat(death.get("queue")).isEqualTo(QUEUE);
        assertThat(death.get("reason")).isEqualTo("rejected");
        assertThat(death.get("count")).isEqualTo(1L);
        assertThat(admin.getQueueInfo(QUEUE).getMessageCount()).isZero();

        var random = ThreadLocalRandom.current();
        String pan = "400000" + random.nextLong(1_000_000_000L, 10_000_000_000L);
        String rrn = String.valueOf(random.nextLong(100_000_000_000L, 1_000_000_000_000L));
        Instant now = Instant.now();
        TransactionRequest valid = new TransactionRequest(UUID.randomUUID(), "0100", stan, rrn, pan,
                "000000", AMOUNT, "643", "TERM0001", "POS", "MERCH0000000001", "5411", "ACQ001",
                "ISS001", BigDecimal.ZERO, TransactionStatus.APPROVED, null, "AB1234", 1, now, now);
        rabbit.convertAndSend(EXCHANGE, ROUTING_KEY, valid);

        assertLogged(rrn, pan);
    }

    private void assertLogged(String rrn, String pan) {
        await().atMost(5, SECONDS).pollInterval(100, MILLISECONDS).untilAsserted(() ->
                assertThat(db.queryForObject("SELECT count(*) FROM transactions WHERE rrn = ? AND stan = ? "
                        + "AND pan = ? AND amount = ? AND status = 'APPROVED'",
                        Integer.class, rrn, stan, pan, AMOUNT)).isOne());
    }

    private RestClient client(GenericContainer<?> service) {
        return RestClient.builder()
                .baseUrl("http://" + service.getHost() + ":" + service.getMappedPort(8080))
                .requestFactory(new SimpleClientHttpRequestFactory())
                .build();
    }
}
