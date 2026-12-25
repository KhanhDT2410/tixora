package com.tixora.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.tixora.backend.entity.BookingOutbox;

public interface BookingOutboxRepository extends JpaRepository<BookingOutbox, UUID> {
    List<BookingOutbox> findByPublishedAtIsNullOrderByCreatedAtAscMessageIdAsc(Pageable pageable);

    @Query("""
            SELECT o.messageId AS messageId, o.reservation.id AS reservationId
            FROM BookingOutbox o
            WHERE o.publishedAt IS NULL
            ORDER BY o.createdAt, o.messageId
            """)
    List<PendingMessage> findUnpublished(Pageable pageable);

    @Transactional
    @Modifying
    @Query("""
            UPDATE BookingOutbox o SET o.publishedAt = :publishedAt
            WHERE o.messageId = :id AND o.publishedAt IS NULL
            """)
    void markPublished(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);

    interface PendingMessage {
        UUID getMessageId();
        UUID getReservationId();
    }
}
