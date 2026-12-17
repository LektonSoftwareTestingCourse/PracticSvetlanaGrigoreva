package com.processing.cardmanagement.repositories;

import com.processing.cardmanagement.exceptions.PanCollisionException;
import com.processing.cardmanagement.mappers.CardExpiryDateMapper;
import com.processing.cardmanagement.mappers.CardPersistenceMapper;
import com.processing.cardmanagement.models.Card;
import com.processing.cardmanagement.models.CardStatus;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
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
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({CardRepositoryPersistenceAdapter.class, CardExpiryDateMapper.class, CardRepositoryIT.MapperConfig.class})
class CardRepositoryIT {
    @TestConfiguration
    @ComponentScan(basePackageClasses = CardPersistenceMapper.class, useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = CardPersistenceMapper.class))
    static class MapperConfig {
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CardRepository repository;

    private String pan;

    @BeforeEach
    void prepare() {
        tx.executeWithoutResult(status -> jdbc.execute("TRUNCATE cards RESTART IDENTITY CASCADE"));
        pan = "400000" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 10_000_000_000L);
    }

    @Test
    void shouldCreateAndFindCard() {
        Card card = newCard();

        create(card);

        assertStored(card);
    }

    @Test
    void shouldRejectDuplicateActivePan() {
        Card original = newCard();
        create(original);
        Card duplicate = newCard();

        assertThatThrownBy(() -> create(duplicate)).isInstanceOf(PanCollisionException.class);

        assertStored(original);
    }

    @Test
    void shouldReusePanOfDeletedCard() {
        create(newCard().deleted());
        Card replacement = newCard();

        create(replacement);

        assertStored(replacement);
    }

    private Card newCard() {
        return new Card(UUID.randomUUID(), pan, "400000", "IVAN IVANOV", YearMonth.of(2030, 6),
                CardStatus.ACTIVE, "643", BigDecimal.valueOf(10000), BigDecimal.valueOf(50000),
                BigDecimal.valueOf(25000), "ISS001", Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private void create(Card card) {
        tx.executeWithoutResult(status -> repository.create(card));
    }

    private void assertStored(Card card) {
        tx.executeWithoutResult(status -> assertThat(repository.findByPan(pan)).hasValueSatisfying(found ->
                assertThat(found).usingRecursiveComparison()
                        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                        .isEqualTo(card)));
    }
}
