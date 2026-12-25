package com.tixora.backend.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tixora.backend.entity.Event;

public interface EventRepository extends JpaRepository<Event, Long> {
    Slice<Event> findAllByOrderByStartsAtAscIdAsc(Pageable pageable);

    Slice<Event> findByNameContainingIgnoreCaseOrderByStartsAtAscIdAsc(String name, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Event> findLockedById(Long id);

    @Query(value = "SELECT set_config('lock_timeout', :timeout, true)", nativeQuery = true)
    String setTransactionLockTimeout(@Param("timeout") String timeout);

    @Query(value = """
            SELECT e.id AS "eventId", e.total_capacity AS "totalCapacity",
                   COALESCE(SUM(r.quantity) FILTER (WHERE r.status = 'CONFIRMED'), 0) AS "soldQuantity",
                   COALESCE(SUM(r.quantity) FILTER (WHERE r.status = 'PENDING'), 0) AS "heldQuantity"
            FROM events e
            LEFT JOIN reservations r ON r.event_id = e.id
                AND (r.status = 'CONFIRMED' OR (r.status = 'PENDING' AND r.expires_at > :serverTime))
            WHERE e.id IN (:eventIds)
            GROUP BY e.id, e.total_capacity
            """, nativeQuery = true)
    List<InventoryTotals> findInventory(
            @Param("eventIds") Collection<Long> eventIds, @Param("serverTime") Instant serverTime);

    interface InventoryTotals {
        Long getEventId();
        int getTotalCapacity();
        long getSoldQuantity();
        long getHeldQuantity();
    }
}
