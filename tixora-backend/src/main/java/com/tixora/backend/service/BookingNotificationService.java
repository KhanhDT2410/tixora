package com.tixora.backend.service;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tixora.backend.repository.ProcessedMessageRepository;

@Service
public class BookingNotificationService {
    private final ProcessedMessageRepository messages;
    private final Clock clock;

    public BookingNotificationService(ProcessedMessageRepository messages, Clock clock) {
        this.messages = messages;
        this.clock = clock;
    }

    @Transactional
    public boolean record(UUID messageId) {
        return messages.insertIfAbsent(messageId, clock.instant()) == 1;
    }
}
