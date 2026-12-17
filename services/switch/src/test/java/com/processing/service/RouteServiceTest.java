package com.processing.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.common.dto.authorization.*;
import com.processing.exception.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@ExtendWith(MockitoExtension.class)
class RouteServiceTest {
    @Mock RoutingService routing;
    @Mock AuthorizationClient auth;
    @Mock AcquiringFeeClient fees;
    @Mock LoggerClient logger;
    RouteService service;

    @BeforeEach
    void setUp() {
        service = new RouteService(routing, auth, fees, logger);
    }

    @ParameterizedTest
    @CsvSource({"APPROVED,true,00", "DECLINED,true,05", "DECLINED,false,05"})
    void shouldReturnResponseWhenCompensationNotNeeded(String status, boolean logged, String code) {
        // Arrange
        var response =
                new AuthorizationResponse(
                        "0110", "000001", "123", "ABC123", code, status, null, null);
        when(routing.getIssuerIdByPan(any())).thenReturn("ISS001");
        when(auth.authorize(any())).thenReturn(response);
        when(logger.log(any())).thenReturn(logged);
        // Act
        var actual = service.route(request("4000001234567890", BigDecimal.TEN));
        // Assert
        assertThat(actual).isEqualTo(response);
        verify(logger)
                .log(
                        argThat(
                                tx ->
                                        tx.amount().equals(BigDecimal.TEN)
                                                && tx.status().name().equals(status)));
        verify(auth, never()).rollback(any(), any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"APPROVED", "DECLINED"})
    void shouldCompensateWhenApprovedPaymentNotLogged(String status) {
        // Arrange
        var input = request("4000001234567890", BigDecimal.TEN);
        when(routing.getIssuerIdByPan(any())).thenReturn("ISS001");
        when(auth.authorize(any()))
                .thenReturn(
                        new AuthorizationResponse(
                                "0110", "000001", "123", "ABC123", "00", "APPROVED", null, 1));
        when(auth.rollback(any(), eq("123")))
                .thenReturn(
                        Optional.ofNullable(status)
                                .map(s -> new RollbackResponse("123", "00", s, null, 1))
                                .orElse(null));
        // Act
        var actual = service.route(input);
        // Assert
        assertThat(actual.responseCode()).isEqualTo("96");
        verify(auth).rollback(input, "123");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"123", "9999991234567890"})
    void shouldDeclineWhenBinUnknown(String pan) {
        // Arrange
        when(routing.getIssuerIdByPan(pan)).thenThrow(new UnknownBinException("unknown"));
        // Act
        var actual = service.route(request(pan, BigDecimal.TEN));
        // Assert
        assertThat(actual.responseCode()).isEqualTo("14");
        verify(logger).log(any());
    }

    @Test
    void shouldDeclineWhenAuthorizationUnavailable() {
        // Arrange
        when(routing.getIssuerIdByPan(any())).thenReturn("ISS001");
        when(auth.authorize(any())).thenThrow(new AuthorizationException("000001", 1, "down"));
        // Act
        var actual = service.route(request("4000001234567890", BigDecimal.TEN));
        // Assert
        assertThat(actual.responseCode()).isEqualTo("05");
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
