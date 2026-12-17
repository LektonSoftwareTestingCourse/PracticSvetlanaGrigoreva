package com.processing.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.processing.common.dto.transactionlogger.TransactionRequest;
import com.processing.config.RabbitMQConfig;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.provider.*;
import org.mockito.*;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.*;
import java.util.*;

class LoggerClientTest {
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final LoggerClient client = new LoggerClient(rabbit);

    @Test
    void shouldPublishWhenBrokerAvailable() {
        // Arrange
        var transaction = mock(TransactionRequest.class);
        // Act
        boolean actual = client.log(transaction);
        // Assert
        assertThat(actual).isTrue();
        verify(rabbit)
                .convertAndSend(RabbitMQConfig.EXCHANGE, RabbitMQConfig.ROUTING_KEY, transaction);
    }

    @Test
    void shouldReturnFalseWhenBrokerUnavailable() {
        // Arrange
        var transaction = mock(TransactionRequest.class);
        doThrow(new AmqpException("offline"))
                .when(rabbit)
                .convertAndSend(RabbitMQConfig.EXCHANGE, RabbitMQConfig.ROUTING_KEY, transaction);
        // Act
        boolean actual = client.log(transaction);
        // Assert
        assertThat(actual).isFalse();
    }
}
