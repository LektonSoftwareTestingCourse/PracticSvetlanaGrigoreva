package com.processing.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;

import java.time.*;
import java.util.*;

class AuthorizationRequestNormalizerTest {
    @ParameterizedTest
    @CsvSource(
            value = {
                "NULL|NULL",
                "''|''",
                "' '|' '",
                "T|T0000000",
                "12345678|12345678",
                "123456789|12345678"
            },
            delimiter = '|',
            nullValues = "NULL")
    void shouldNormalizeTerminalWhenLengthVaries(String input, String expected) {
        // Act
        String actual = AuthorizationRequestNormalizer.normalizeTerminalId(input);
        // Assert
        assertThat(actual).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(
            value = {
                "NULL|NULL",
                "''|''",
                "' '|' '",
                "M|M00000000000000",
                "123456789012345|123456789012345",
                "MERCH00000000002|MERCH0000000002",
                "MERCH10000000002|MERCH1000000000",
                "OTHER000000000002|OTHER0000000000",
                "12345678901234567|123456789012345"
            },
            delimiter = '|',
            nullValues = "NULL")
    void shouldNormalizeMerchantWhenFormatVaries(String input, String expected) {
        // Act
        String actual = AuthorizationRequestNormalizer.normalizeMerchantId(input);
        // Assert
        assertThat(actual).isEqualTo(expected);
    }
}
