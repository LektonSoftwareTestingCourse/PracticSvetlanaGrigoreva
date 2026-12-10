package com.processing.cardmanagement.services;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.cardmanagement.events.*;
import com.processing.cardmanagement.exceptions.*;
import com.processing.cardmanagement.models.Card;
import com.processing.cardmanagement.options.*;
import com.processing.cardmanagement.repositories.*;
import com.processing.cardmanagement.services.retries.RetryService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.*;

@ExtendWith(MockitoExtension.class)
class CardServiceImplTest {
    @Mock CardRepository cards;
    @Mock ReservationRepository reservations;
    @Mock ReservationRollbackRepository rollbacks;
    @Mock CardServiceSettings settings;
    @Mock CardServiceDefaults defaults;
    @Mock PanGenerator pans;
    @Mock CardEventNotifier events;
    @Mock BinIssuerService bins;
    @Mock RetryService retries;
    @Mock TransactionRunner transactions;
    CardServiceImpl service;

    @BeforeEach
    void setUp() {
        service =
                new CardServiceImpl(
                        cards,
                        reservations,
                        rollbacks,
                        settings,
                        defaults,
                        pans,
                        events,
                        bins,
                        retries,
                        transactions);
    }

    @Test
    void shouldReturnCardWhenPanKnown() {
        // Arrange
        Card expected = mock(Card.class);
        when(cards.findByPan("4000001234567890")).thenReturn(Optional.of(expected));
        // Act
        var actual = service.getCard("4000001234567890");
        // Assert
        assertThat(actual).isSameAs(expected);
    }

    @Test
    void shouldRejectWhenPanUnknown() {
        // Act
        Throwable thrown = catchThrowable(() -> service.getCard("4000001234567890"));
        // Assert
        assertThat(thrown).isInstanceOf(CardNotFoundException.class);
    }

    @Test
    void shouldRejectWhenPageTooLarge() {
        // Arrange
        when(settings.maxPageLimit()).thenReturn(100);
        // Act
        Throwable thrown =
                catchThrowable(() -> service.getCards(101, null, null, null, null, null, null));
        // Assert
        assertThat(thrown).isInstanceOf(TooLargeLimitException.class);
    }

    @Test
    void shouldReturnCountAndPublishEventWhenCountingCards() {
        // Arrange
        when(cards.countAllCards()).thenReturn(42L);
        // Act
        long actual = service.countAllCardsAndUpdate();
        // Assert
        assertThat(actual).isEqualTo(42L);
        verify(events).notifyListeners(any(CardsAmountUpdatedEvent.class));
    }
}
