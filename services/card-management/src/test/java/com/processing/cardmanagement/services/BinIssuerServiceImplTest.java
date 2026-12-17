package com.processing.cardmanagement.services;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.cardmanagement.exceptions.*;
import com.processing.cardmanagement.models.BinIssuer;
import com.processing.cardmanagement.repositories.BinIssuerRepository;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.*;

@ExtendWith(MockitoExtension.class)
class BinIssuerServiceImplTest {
    @Mock BinIssuerRepository repository;
    BinIssuerServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new BinIssuerServiceImpl(repository);
    }

    @Test
    void shouldReturnIssuerWhenBinExists() {
        // Arrange
        when(repository.findByBin("400000"))
                .thenReturn(Optional.of(new BinIssuer("400000", "ISS001")));
        // Act
        var actual = service.getIssuerId("400000");
        // Assert
        assertThat(actual).isEqualTo("ISS001");
    }

    @Test
    void shouldRejectWhenBinUnknown() {
        // Act
        Throwable thrown = catchThrowable(() -> service.getIssuerId("999999"));
        // Assert
        assertThat(thrown).isInstanceOf(BinNotFoundException.class);
    }

    @Test
    void shouldRejectCreationWhenBinExists() {
        // Arrange
        when(repository.existsByBin("400000")).thenReturn(true);
        // Act
        Throwable thrown = catchThrowable(() -> service.create("400000", "ISS001"));
        // Assert
        assertThat(thrown).isInstanceOf(BinAlreadyExistException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void shouldDeleteWhenBinExists() {
        // Arrange
        when(repository.existsByBin("400000")).thenReturn(true);
        // Act
        service.delete("400000");
        // Assert
        verify(repository).deleteByBin("400000");
    }

    @Test
    void shouldRejectDeletionWhenBinUnknown() {
        // Act
        Throwable thrown = catchThrowable(() -> service.delete("999999"));
        // Assert
        assertThat(thrown).isInstanceOf(BinNotFoundException.class);
        verify(repository, never()).deleteByBin(any());
    }
}
