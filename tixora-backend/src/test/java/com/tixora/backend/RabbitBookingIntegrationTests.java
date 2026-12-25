package com.tixora.backend;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.messaging.BookingConfirmedPublisher;
import com.tixora.backend.service.BookingNotificationService;
import com.tixora.backend.service.BookingOutboxService;
import com.tixora.backend.service.BookingService;
import com.tixora.backend.service.EventService;
import tools.jackson.databind.json.JsonMapper;

import static com.tixora.backend.IntegrationServices.eventually;
import static com.tixora.backend.config.BookingMessagingConfiguration.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
class RabbitBookingIntegrationTests {
    @Autowired BookingService booking;
    @Autowired EventService events;
    @Autowired BookingOutboxService outbox;
    @Autowired BookingConfirmedPublisher publisher;
    @MockitoSpyBean BookingNotificationService notifications;
    @Autowired RabbitListenerEndpointRegistry listeners;
    @Autowired RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;

    @BeforeEach
    void prepareBroker() {
        assertThat(System.getenv("TIXORA_TEST_RABBIT_CONTAINER")).matches("tixora-test-rabbit-[a-f0-9]{12}");
        assertThat(admin.getQueueInfo(QUEUE)).isNotNull();
        admin.purgeQueue(QUEUE, false);
        admin.purgeQueue(DEAD_LETTER_QUEUE, false);
    }

    @AfterEach
    void stopListener() {
        listeners.getListenerContainer("bookingNotifications").stop();
    }

    @Test
    void outboxPublishesPersistentMessageAndDuplicateLogsOnce(CapturedOutput output) throws Exception {
        Paid paid = pay();
        assertThat(isPublished(paid.messageId())).isFalse();
        outbox.publishPending();
        assertThat(isPublished(paid.messageId())).isTrue();

        Message sent = rabbit.receive(QUEUE, 5000);
        assertThat(sent).isNotNull();
        assertThat(sent.getMessageProperties().getMessageId()).isEqualTo(paid.messageId().toString());
        assertThat(sent.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(json.readTree(sent.getBody()).path("reservationId").asString()).isEqualTo(paid.reservationId().toString());
        assertThat(publisher.publish(paid.messageId(), paid.reservationId())).isTrue();
        assertThat(publisher.publish(paid.messageId(), paid.reservationId())).isTrue();
        listeners.getListenerContainer("bookingNotifications").start();

        verify(notifications, timeout(10000).times(2)).record(paid.messageId());
        eventually(Duration.ofSeconds(5), () -> {
            assertThat(processedCount(paid.messageId())).isEqualTo(1);
            assertThat(output.getAll().lines().filter(line ->
                    line.contains("Simulated booking notification processed: messageId=" + paid.messageId())).count())
                    .isEqualTo(1);
        });
    }

    @Test
    void unroutablePublishLeavesRowPendingUntilTheBindingIsRestored() {
        Paid paid = pay();
        var binding = new Binding(QUEUE, Binding.DestinationType.QUEUE, EXCHANGE, ROUTING_KEY, Map.of());
        admin.removeBinding(binding);
        try {
            outbox.publishPending();
            assertThat(isPublished(paid.messageId())).isFalse();
            assertThat(rabbit.receive(QUEUE)).isNull();
        } finally {
            admin.declareBinding(binding);
        }
        outbox.publishPending();
        assertThat(isPublished(paid.messageId())).isTrue();
        assertThat(rabbit.receive(QUEUE, 5000).getMessageProperties().getMessageId())
                .isEqualTo(paid.messageId().toString());
    }

    @Test
    void brokerOutagePreservesPaidBookingAndRelayRecovers() throws Exception {
        IntegrationServices.docker("stop", "TIXORA_TEST_RABBIT_CONTAINER", "tixora-test-rabbit-");
        Paid paid;
        try {
            paid = pay();
            outbox.publishPending();
            assertThat(isPublished(paid.messageId())).isFalse();
        } finally {
            IntegrationServices.docker("start", "TIXORA_TEST_RABBIT_CONTAINER", "tixora-test-rabbit-");
        }
        eventually(Duration.ofSeconds(45), () -> assertThat(admin.getQueueInfo(QUEUE)).isNotNull());
        outbox.publishPending();
        assertThat(isPublished(paid.messageId())).isTrue();
        assertThat(rabbit.receive(QUEUE, 5000).getMessageProperties().getMessageId())
                .isEqualTo(paid.messageId().toString());
    }

    @Test
    void processingFailureRetriesThreeTimesAndDeadLetters() {
        UUID messageId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        var attempts = new AtomicInteger();
        doAnswer(invocation -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("Simulated notification database failure");
        }).when(notifications).record(messageId);
        listeners.getListenerContainer("bookingNotifications").start();
        long started = System.nanoTime();
        assertThat(publisher.publish(messageId, reservationId)).isTrue();
        Message dead = rabbit.receive(DEAD_LETTER_QUEUE, 12000);
        assertThat(dead).isNotNull();
        assertThat(dead.getMessageProperties().getMessageId()).isEqualTo(messageId.toString());
        assertThat(dead.getMessageProperties().getXDeathHeader()).isNotEmpty();
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(2800));
        assertThat(processedCount(messageId)).isZero();
    }

    @Test
    void recordCommitsBeforeTheDeliveryIsAcknowledged() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        CountDownLatch processingStarted = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        doAnswer(invocation -> {
            processingStarted.countDown();
            if (!allowCommit.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test processing timed out.");
            return 1;
        }).when(notifications).record(messageId);
        listeners.getListenerContainer("bookingNotifications").start();
        assertThat(publisher.publish(messageId, reservationId)).isTrue();
        assertThat(processingStarted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(rabbit.receive(QUEUE)).isNull();
        allowCommit.countDown();
        verify(notifications, timeout(5000)).record(messageId);
        eventually(Duration.ofSeconds(5), () -> {
            assertThat(rabbit.receive(QUEUE)).isNull();
            assertThat(listeners.getListenerContainer("bookingNotifications").isRunning()).isTrue();
        });
    }

    private Paid pay() {
        String eventId = events.create(new EventWriteRequest("Rabbit verification", "Description", "Location",
                Instant.now().plusSeconds(3600).toString(), "100", 3)).id();
        var hold = booking.create(new ReservationCreateRequest(eventId, 2), "owner");
        assertThat(booking.confirm(hold.id(), "owner").ticketIds()).hasSize(2);
        UUID messageId = jdbc.queryForObject("SELECT message_id FROM booking_outbox WHERE reservation_id = ?",
                UUID.class, hold.id());
        assertThat(messageId).isNotNull();
        return new Paid(hold.id(), messageId);
    }

    private boolean isPublished(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT published_at IS NOT NULL FROM booking_outbox WHERE message_id = ?", Boolean.class, id));
    }

    private int processedCount(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE message_id = ?", Integer.class, id);
    }

    private record Paid(UUID reservationId, UUID messageId) {}
}
