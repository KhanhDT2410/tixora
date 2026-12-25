package com.tixora.backend.service;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.tixora.backend.messaging.BookingConfirmedPublisher;
import com.tixora.backend.repository.BookingOutboxRepository;

@Service
public class BookingOutboxService {
    private final BookingOutboxRepository outbox;
    private final BookingConfirmedPublisher publisher;
    private final Clock clock;
    private final PageRequest batch;

    public BookingOutboxService(BookingOutboxRepository outbox, BookingConfirmedPublisher publisher, Clock clock,
            @Value("${tixora.outbox.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.clock = clock;
        this.batch = PageRequest.of(0, batchSize);
    }

    public synchronized void publishPending() {
        for (var message : outbox.findUnpublished(batch)) {
            if (!publisher.publish(message.getMessageId(), message.getReservationId())) return;
            outbox.markPublished(message.getMessageId(), clock.instant());
        }
    }
}
