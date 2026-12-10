package com.processing.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.config.SwitchProperties;
import com.processing.exception.UnknownBinException;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;

import java.time.*;
import java.util.*;

class RoutingServiceTest {
    private final RoutingService service =
            new RoutingService(
                    new SwitchProperties(
                            "1", Map.of("400000", "ISS001"), null, null, null, null, null, null));

    @ParameterizedTest
    @ValueSource(strings = {"400000", "4000001234567890"})
    void shouldResolveIssuerWhenBinKnown(String pan) {
        // Act
        String actual = service.getIssuerIdByPan(pan);
        // Assert
        assertThat(actual).isEqualTo("ISS001");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"4", "40000", "9999991234567890"})
    void shouldRejectWhenBinUnknown(String pan) {
        // Act
        Throwable thrown = catchThrowable(() -> service.getIssuerIdByPan(pan));
        // Assert
        assertThat(thrown).isInstanceOf(UnknownBinException.class);
    }
}
