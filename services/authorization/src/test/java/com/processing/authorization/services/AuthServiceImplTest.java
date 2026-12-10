package com.processing.authorization.services;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.authorization.client.*;
import com.processing.authorization.events.*;
import com.processing.authorization.exceptions.CardNotFoundException;
import com.processing.authorization.repositories.LimitUsageRepository;
import com.processing.common.dto.authorization.*;
import com.processing.common.dto.cardmanagement.*;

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
class AuthServiceImplTest {
    @Mock LimitUsageRepository limits;
    @Mock AuthorizationEventNotifier events;
    @Mock BinLookupClient bins;
    @Mock CardManagementClient cards;
    AuthServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuthServiceImpl(limits, events, bins, cards);
    }

    @ParameterizedTest
    @ValueSource(strings = {"9.99", "10"})
    void shouldApproveWhenBalanceSufficient(String amount) {
        // Arrange
        when(cards.getCard(any())).thenReturn(card(CardModelStatus.ACTIVE));
        when(bins.getIssuerId(any())).thenReturn(Optional.of("ISS001"));
        when(limits.upsertLimitUsage(any(), any(), any(), any(), any())).thenReturn(1);
        // Act
        var actual =
                service.authorize(
                        request("4000001234567890", new BigDecimal(amount)), Instant.now());
        // Assert
        assertThat(actual.status()).isEqualTo("APPROVED");
        assertThat(actual.rrn()).isNotBlank();
        assertThat(actual.authCode()).matches("[A-Z0-9]{6}");
        verify(cards).reserve(eq(new BigDecimal(amount)), eq(actual.rrn()), eq("4000001234567890"));
        verify(events).notify(any(AuthServiceAuthorizeEvent.class));
    }

    @ParameterizedTest
    @EnumSource(value = CardModelStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "ACTIVE")
    void shouldDeclineWhenCardNotActive(CardModelStatus status) {
        // Arrange
        when(cards.getCard(any())).thenReturn(card(status));
        when(bins.getIssuerId(any())).thenReturn(Optional.empty());
        // Act
        var actual = service.authorize(request("4000001234567890", BigDecimal.ONE), Instant.now());
        // Assert
        assertThat(actual.status()).isEqualTo("DECLINED");
        assertThat(actual.declineReason()).isEqualTo("CARD_" + status.name());
        verify(events).notify(any(AuthorizationEvent.class));
        verify(cards, never()).reserve(any(), any(), any());
    }

    @Test
    void shouldDeclineWhenCardMissing() {
        // Arrange
        when(cards.getCard(any())).thenThrow(new CardNotFoundException("unknown"));
        // Act
        var actual = service.authorize(request("4000001234567890", BigDecimal.ONE), Instant.now());
        // Assert
        assertThat(actual.declineReason()).isEqualTo("CARD_NOT_FOUND");
        verify(events).notify(any(AuthServiceAuthDeclineNoCardEvent.class));
    }

    @Test
    void shouldDeclineWhenLimitExceeded() {
        // Arrange
        when(cards.getCard(any())).thenReturn(card(CardModelStatus.ACTIVE));
        when(bins.getIssuerId(any())).thenReturn(Optional.empty());
        // Act
        var actual = service.authorize(request("4000001234567890", BigDecimal.ONE), Instant.now());
        // Assert
        assertThat(actual.responseCode()).isEqualTo("61");
        verify(cards, never()).reserve(any(), any(), any());
    }

    @ParameterizedTest
    @MethodSource("decliningRequests")
    void shouldDeclineWhenFundsOrExpiryInvalid(
            BigDecimal amount, Instant transmission, String reason) {
        // Arrange
        when(cards.getCard(any())).thenReturn(card(CardModelStatus.ACTIVE));
        when(bins.getIssuerId(any())).thenReturn(Optional.empty());
        var original = request("4000001234567890", amount);
        var input =
                new AuthorizationRequest(
                        original.mti(),
                        original.stan(),
                        original.pan(),
                        original.processingCode(),
                        amount,
                        original.currencyCode(),
                        transmission,
                        original.terminalId(),
                        original.terminalType(),
                        original.merchantId(),
                        original.mcc(),
                        original.acquirerId(),
                        original.issuerId());
        // Act
        var actual = service.authorize(input, Instant.now());
        // Assert
        assertThat(actual.status()).isEqualTo("DECLINED");
        assertThat(actual.declineReason()).isEqualTo(reason);
        verify(cards, never()).reserve(any(), any(), any());
        verify(events).notify(any(AuthorizationEvent.class));
    }

    private static java.util.stream.Stream<Arguments> decliningRequests() {
        return java.util.stream.Stream.of(
                Arguments.of(
                        new BigDecimal("10.01"),
                        Instant.parse("2026-01-31T12:00:00Z"),
                        "INSUFFICIENT_FUNDS"),
                Arguments.of(
                        BigDecimal.ONE, Instant.parse("2028-01-01T00:00:00Z"), "CARD_EXPIRED"));
    }

    private CardModel card(CardModelStatus status) {
        return new CardModel(
                new UUID(0, 1),
                "4000001234567890",
                "400000",
                "IVAN IVANOV",
                YearMonth.of(2027, 12),
                status,
                "643",
                BigDecimal.TEN,
                BigDecimal.valueOf(100),
                BigDecimal.TEN,
                "ISS001",
                Instant.EPOCH);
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
