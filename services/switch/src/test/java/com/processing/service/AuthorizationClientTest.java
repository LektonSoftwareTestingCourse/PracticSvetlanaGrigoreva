package com.processing.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.common.dto.authorization.*;
import com.processing.config.SwitchProperties;
import com.processing.exception.AuthorizationException;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

class AuthorizationClientTest {
    private final RestClient rest = mock(RestClient.class, RETURNS_DEEP_STUBS);
    private final CircuitBreaker breaker = CircuitBreaker.ofDefaults("unit");
    private final AuthorizationClient client =
            new AuthorizationClient(
                    new SwitchProperties(
                            "1",
                            Map.of(),
                            "http://auth",
                            null,
                            null,
                            null,
                            new SwitchProperties.RetryProperties(1, List.of()),
                            null),
                    rest,
                    Retry.of(
                            "unit",
                            io.github.resilience4j.retry.RetryConfig.custom()
                                    .maxAttempts(1)
                                    .build()),
                    breaker);

    @ParameterizedTest
    @ValueSource(strings = {"APPROVED", "DECLINED"})
    void shouldReturnResponseWhenStatusValid(String status) {
        // Arrange
        var response =
                new AuthorizationResponse("0110", "000001", "123", null, "00", status, null, 1);
        when(rest.post()
                        .uri(anyString())
                        .body(any(AuthorizationRequest.class))
                        .retrieve()
                        .onStatus(any(), any())
                        .body(AuthorizationResponse.class))
                .thenReturn(response);
        // Act
        var actual = client.authorize(request("4000001234567890", BigDecimal.TEN));
        // Assert
        assertThat(actual).isEqualTo(response);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"UNKNOWN"})
    void shouldFailWhenResponseInvalid(String status) {
        // Arrange
        var response =
                Optional.ofNullable(status)
                        .map(
                                s ->
                                        new AuthorizationResponse(
                                                "0110", "000001", null, null, "05", s, null, 1))
                        .orElse(null);
        when(rest.post()
                        .uri(anyString())
                        .body(any(AuthorizationRequest.class))
                        .retrieve()
                        .onStatus(any(), any())
                        .body(AuthorizationResponse.class))
                .thenReturn(response);
        // Act
        Throwable thrown =
                catchThrowable(() -> client.authorize(request("4000001234567890", BigDecimal.TEN)));
        // Assert
        assertThat(thrown).isInstanceOf(AuthorizationException.class);
    }

    @Test
    void shouldFailWhenCircuitOpen() {
        // Arrange
        breaker.transitionToOpenState();
        // Act
        Throwable thrown =
                catchThrowable(() -> client.authorize(request("4000001234567890", BigDecimal.TEN)));
        // Assert
        assertThat(thrown)
                .isInstanceOf(AuthorizationException.class)
                .hasMessageContaining("Circuit breaker open");
    }

    @ParameterizedTest
    @ValueSource(strings = {"APPROVED", "DECLINED"})
    void shouldReturnRollbackWhenStatusValid(String status) {
        // Arrange
        var response = new RollbackResponse("123", "00", status, null, 1);
        when(rest.post()
                        .uri(anyString())
                        .body(any(RollbackRequest.class))
                        .retrieve()
                        .onStatus(any(), any())
                        .body(RollbackResponse.class))
                .thenReturn(response);
        // Act
        var actual = client.rollback(request("4000001234567890", BigDecimal.TEN), "123");
        // Assert
        assertThat(actual).isEqualTo(response);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"UNKNOWN"})
    void shouldReturnNullWhenRollbackInvalid(String status) {
        // Arrange
        var response =
                Optional.ofNullable(status)
                        .map(s -> new RollbackResponse("123", "05", s, null, 1))
                        .orElse(null);
        when(rest.post()
                        .uri(anyString())
                        .body(any(RollbackRequest.class))
                        .retrieve()
                        .onStatus(any(), any())
                        .body(RollbackResponse.class))
                .thenReturn(response);
        // Act
        var actual = client.rollback(request("4000001234567890", BigDecimal.TEN), "123");
        // Assert
        assertThat(actual).isNull();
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
