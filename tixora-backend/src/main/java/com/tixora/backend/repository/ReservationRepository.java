package com.tixora.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tixora.backend.entity.Reservation;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {
    @Query(value = "SELECT event_id FROM reservations WHERE id = :id", nativeQuery = true)
    Optional<Long> findEventId(@Param("id") UUID id);

    Optional<Reservation> findByIdAndOwnerSub(UUID id, String ownerSub);

    @EntityGraph(attributePaths = "event")
    List<Reservation> findByOwnerSubOrderByCreatedAtDescIdDesc(String ownerSub);

    @EntityGraph(attributePaths = "event")
    Slice<Reservation> findByOwnerSubOrderByCreatedAtDescIdDesc(String ownerSub, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findLockedById(UUID id);

    @Query(value = """
            SELECT COALESCE(SUM(quantity), 0)
            FROM reservations
            WHERE event_id = :eventId AND status = 'CONFIRMED'
            """, nativeQuery = true)
    long sumSoldQuantity(@Param("eventId") Long eventId);

    @Query(value = """
            SELECT COALESCE(SUM(quantity), 0)
            FROM reservations
            WHERE event_id = :eventId AND status = 'PENDING' AND expires_at > :serverTime
            """, nativeQuery = true)
    long sumActiveHeldQuantity(@Param("eventId") Long eventId, @Param("serverTime") Instant serverTime);

    @Query(value = """
            SELECT COALESCE(SUM(quantity), 0)
            FROM reservations
            WHERE event_id = :eventId AND owner_sub = :ownerSub
              AND (status = 'CONFIRMED' OR (status = 'PENDING' AND expires_at > :serverTime))
            """, nativeQuery = true)
    long sumUserAllocation(@Param("eventId") Long eventId, @Param("ownerSub") String ownerSub,
            @Param("serverTime") Instant serverTime);

    @Query(value = """
            SELECT id
            FROM reservations
            WHERE status = 'PENDING' AND expires_at <= :serverTime
            ORDER BY expires_at, id
            """, nativeQuery = true)
    List<UUID> findExpiredPendingIds(@Param("serverTime") Instant serverTime, Pageable pageable);
}
