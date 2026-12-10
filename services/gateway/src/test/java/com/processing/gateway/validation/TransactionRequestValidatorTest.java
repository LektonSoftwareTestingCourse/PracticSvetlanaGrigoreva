package com.processing.gateway.validation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.common.dto.authorization.AuthorizationRequest;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

class TransactionRequestValidatorTest {
    private final TransactionRequestValidator validator = new TransactionRequestValidator();

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "1", "1000000"})
    void shouldAcceptWhenAmountPositive(String amount) {
        // Arrange
        var input = request("4000001234567890", new BigDecimal(amount));
        // Act
        Throwable thrown = catchThrowable(() -> validator.validate(input));
        // Assert
        assertThat(thrown).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "400000123456789", "40000012345678901", "400000123456789X"})
    void shouldRejectWhenPanInvalid(String pan) {
        // Arrange
        var input = request(pan, BigDecimal.TEN);
        // Act
        Throwable thrown = catchThrowable(() -> validator.validate(input));
        // Assert
        assertThat(thrown)
                .isInstanceOf(TransactionValidationException.class)
                .hasMessageContaining("pan");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01", "-100"})
    void shouldRejectWhenAmountNotPositive(String amount) {
        // Arrange
        var input = request("4000001234567890", new BigDecimal(amount));
        // Act
        Throwable thrown = catchThrowable(() -> validator.validate(input));
        // Assert
        assertThat(thrown)
                .isInstanceOf(TransactionValidationException.class)
                .hasMessageContaining("amount");
    }

    private AuthorizationRequest request(String pan, BigDecimal amount) {
        return new AuthorizationRequest(
                "0100",
                "000001",
                pan,
                "000000",
                amount,
                "643",
                Instant.parse("2026-01-31T12:00:00Z"),
                "TERM0001",
                "POS",
                "MERCH0000000002",
                "5045",
                "ACQ002",
                "ISS001");
    }
}
