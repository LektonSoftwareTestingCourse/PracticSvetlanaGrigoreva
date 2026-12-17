package com.processing.cardmanagement.models;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.cardmanagement.exceptions.InsufficientFundsException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

class CardTest {
    @ParameterizedTest
    @ValueSource(strings = {"0.01", "9.99", "10"})
    void shouldCreateReservationWhenBalanceSufficient(String amount) {
        // Arrange
        var card = activeCard();
        // Act
        var reservation = card.startReservation(new BigDecimal(amount), "123456789012");
        // Assert
        assertThat(reservation.reservationAmount()).isEqualByComparingTo(amount);
        assertThat(reservation.pan()).isEqualTo(card.pan());
        assertThat(card.availableBalance()).isEqualByComparingTo("10");
    }

    @Test
    void shouldRejectReservationWhenFundsInsufficient() {
        // Arrange
        var card = activeCard();
        // Act
        Throwable thrown =
                catchThrowable(
                        () -> card.startReservation(new BigDecimal("10.01"), "123456789012"));
        // Assert
        assertThat(thrown).isInstanceOf(InsufficientFundsException.class);
    }

    @ParameterizedTest
    @EnumSource(value = CardStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "ACTIVE")
    void shouldRejectReservationWhenCardNotActive(CardStatus status) {
        // Arrange
        var card =
                activeCard()
                        .withData(status, BigDecimal.TEN, BigDecimal.valueOf(100), BigDecimal.TEN);
        // Act
        Throwable thrown =
                catchThrowable(() -> card.startReservation(BigDecimal.ONE, "123456789012"));
        // Assert
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1,100", "10,-1", "101,100"})
    void shouldRejectUpdateWhenLimitsInvalid(String daily, String monthly) {
        // Arrange
        var card = activeCard();
        // Act
        Throwable thrown =
                catchThrowable(
                        () ->
                                card.withData(
                                        CardStatus.ACTIVE,
                                        new BigDecimal(daily),
                                        new BigDecimal(monthly),
                                        BigDecimal.TEN));
        // Assert
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    private Card activeCard() {
        return new Card(
                new UUID(0, 1),
                "4000001234567890",
                "400000",
                "IVAN IVANOV",
                YearMonth.of(2027, 12),
                CardStatus.ACTIVE,
                "643",
                BigDecimal.TEN,
                BigDecimal.valueOf(100),
                BigDecimal.TEN,
                "ISS001",
                Instant.EPOCH);
    }
}
