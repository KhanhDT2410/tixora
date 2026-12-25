package com.tixora.backend.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tixora.backend.entity.Ticket;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {
    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.reservation r
            JOIN FETCH r.event
            WHERE r.ownerSub = :ownerSub
              AND r.status = com.tixora.backend.enums.ReservationStatus.CONFIRMED
            ORDER BY r.confirmedAt DESC, t.id ASC
            """)
    List<Ticket> findPurchasedByOwner(@Param("ownerSub") String ownerSub);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.reservation r
            JOIN FETCH r.event
            WHERE r.ownerSub = :ownerSub
              AND r.status = com.tixora.backend.enums.ReservationStatus.CONFIRMED
            ORDER BY r.confirmedAt DESC, t.id ASC
            """)
    Slice<Ticket> findPurchasedByOwner(@Param("ownerSub") String ownerSub, Pageable pageable);

    List<Ticket> findByReservationIdOrderByOrdinalAsc(UUID reservationId);
}
