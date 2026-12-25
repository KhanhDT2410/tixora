package com.tixora.backend.scheduler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.tixora.backend.service.BookingService;

@Component
public class ReservationExpiryScheduler {
    private final BookingService booking;
    private final int batchSize;

    public ReservationExpiryScheduler(BookingService booking,
            @Value("${tixora.booking.expiry-batch-size:100}") int batchSize) {
        if (batchSize < 1) throw new IllegalArgumentException("Expiry batch size must be positive.");
        this.booking = booking;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tixora.booking.expiry-interval-ms:10000}")
    public void expire() {
        for (var id : booking.expiredCandidates(batchSize)) {
            try { booking.expireCandidate(id); }
            catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Could not expire reservation candidate; it will be retried.");
            }
        }
    }
}
