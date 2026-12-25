package com.tixora.backend.messaging;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.tixora.backend.service.BookingNotificationService;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import com.rabbitmq.client.Channel;

import static com.tixora.backend.config.BookingMessagingConfiguration.QUEUE;

@Component
public class BookingNotificationListener implements ChannelAwareMessageListener {
    private static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(BookingNotificationListener.class);
    private final BookingNotificationService notifications;
    private final JsonMapper json;

    public BookingNotificationListener(BookingNotificationService notifications, JsonMapper json) {
        this.notifications = notifications;
        this.json = json;
    }

    @RabbitListener(id = "bookingNotifications", queues = QUEUE)
    @Override
    public void onMessage(Message message, Channel channel) throws Exception {
        UUID messageId;
        BookingConfirmedPublisher.BookingConfirmed payload;
        try {
            String id = message.getMessageProperties().getMessageId();
            if (id == null) throw new IllegalArgumentException("Message ID is required.");
            messageId = UUID.fromString(id);
            if (!messageId.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException("Invalid message ID.");
            payload = json.readValue(message.getBody(), BookingConfirmedPublisher.BookingConfirmed.class);
            if (payload == null || payload.reservationId() == null) {
                throw new IllegalArgumentException("Reservation ID is required.");
            }
        } catch (JacksonException | IllegalArgumentException failure) {
            channel.basicReject(message.getMessageProperties().getDeliveryTag(), false);
            log.warn("Rejected invalid booking confirmation message: {}", failure.getMessage());
            return;
        }

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                if (notifications.record(messageId)) {
                    // The deduplication transaction has committed when record() returns.
                    log.info("Simulated booking notification processed: messageId={} reservationId={}",
                            messageId, payload.reservationId());
                }
                channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
                return;
            } catch (RuntimeException failure) {
                if (attempt == MAX_ATTEMPTS) {
                    log.error("Booking notification failed after {} attempts; rejecting to the dead-letter queue: messageId={}",
                            MAX_ATTEMPTS, messageId, failure);
                    channel.basicNack(message.getMessageProperties().getDeliveryTag(), false, false);
                    return;
                }
                try {
                    Thread.sleep(attempt * 1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    log.warn("Booking notification retry was interrupted; rejecting message: messageId={}", messageId);
                    channel.basicNack(message.getMessageProperties().getDeliveryTag(), false, false);
                    return;
                }
            }
        }
    }
}
