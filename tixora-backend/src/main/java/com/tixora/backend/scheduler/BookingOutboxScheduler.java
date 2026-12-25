package com.tixora.backend.scheduler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.tixora.backend.service.BookingOutboxService;

@Component
@ConditionalOnProperty(name = "tixora.outbox.scheduling-enabled", matchIfMissing = true)
public class BookingOutboxScheduler {
    private final BookingOutboxService outbox;

    public BookingOutboxScheduler(BookingOutboxService outbox) {
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${tixora.outbox.interval-ms:2000}")
    public void relay() {
        outbox.publishPending();
    }
}
