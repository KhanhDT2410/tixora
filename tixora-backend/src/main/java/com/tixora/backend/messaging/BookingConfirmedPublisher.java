package com.tixora.backend.messaging;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import static com.tixora.backend.config.BookingMessagingConfiguration.EXCHANGE;
import static com.tixora.backend.config.BookingMessagingConfiguration.ROUTING_KEY;

@Component
public class BookingConfirmedPublisher {
    private static final Logger log = LoggerFactory.getLogger(BookingConfirmedPublisher.class);
    private final RabbitTemplate rabbit;
    private final JsonMapper json;

    public BookingConfirmedPublisher(RabbitTemplate rabbit, JsonMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    public boolean publish(UUID messageId, UUID reservationId) {
        // Correlation is unique per attempt. The broker message ID is stable across attempts.
        var correlation = new CorrelationData();
        var message = MessageBuilder.withBody(json.writeValueAsBytes(new BookingConfirmed(reservationId)))
                .setContentType("application/json")
                .setMessageId(messageId.toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        try {
            rabbit.send(EXCHANGE, ROUTING_KEY, message, correlation);
            var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (confirm.ack() && correlation.getReturned() == null) return true;
            log.warn("Booking message {} was not confirmed and routed", messageId);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (AmqpException | ExecutionException | TimeoutException failure) {
            log.warn("Booking message {} remains pending: {}", messageId, failure.getClass().getSimpleName());
        }
        return false;
    }

    record BookingConfirmed(UUID reservationId) {}
}
