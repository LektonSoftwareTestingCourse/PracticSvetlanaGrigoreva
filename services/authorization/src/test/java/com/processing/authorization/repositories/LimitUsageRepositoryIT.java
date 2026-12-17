package com.processing.authorization.repositories;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LimitUsageRepositoryIT {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LimitUsageRepository repository;

    private final LocalDate date = LocalDate.now();
    private String pan;

    @BeforeEach
    void prepare() {
        tx.executeWithoutResult(status -> jdbc.execute("TRUNCATE limit_usage RESTART IDENTITY CASCADE"));
        pan = "400000" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L);
    }

    @Test
    void shouldInsertFirstUsage() {
        int affected = upsert(60);

        assertThat(affected).isOne();
        assertUsage(60);
    }

    @Test
    void shouldAccumulateAmountsInOneRow() {
        assertThat(upsert(60)).isOne();

        int affected = upsert(40);

        assertThat(affected).isOne();
        assertUsage(100);
    }

    @Test
    void shouldLeaveUsageUnchangedAboveDailyLimit() {
        assertThat(upsert(60)).isOne();

        int affected = upsert(41);

        assertThat(affected).isZero();
        assertUsage(60);
    }

    private int upsert(int amount) {
        return tx.execute(status -> repository.upsertLimitUsage(pan, date, BigDecimal.valueOf(amount),
                BigDecimal.valueOf(100), BigDecimal.valueOf(1000)));
    }

    private void assertUsage(int expected) {
        tx.executeWithoutResult(status -> assertThat(repository.findAll()).singleElement().satisfies(usage -> {
            assertThat(usage.getPan()).isEqualTo(pan);
            assertThat(usage.getUsageDate()).isEqualTo(date);
            assertThat(usage.getDailyAmount()).isEqualByComparingTo(BigDecimal.valueOf(expected));
            assertThat(usage.getMonthlyAmount()).isEqualByComparingTo(BigDecimal.valueOf(expected));
        }));
    }
}
