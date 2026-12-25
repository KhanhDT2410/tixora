# Concurrency and Transaction Design

**Status: Approved and complete.** See [Database Design](02-database-design.md) and [Decisions](../DECISIONS.md).

## Transactions, locking, and time

- Run each inventory mutation in a short PostgreSQL READ COMMITTED transaction owned by an application service. Validate request shape before opening the transaction. Verify ownership and business eligibility inside it.
- Lock the event row first and the reservation row second when needed. A preliminary scalar lookup may locate the event ID. Recheck the reservation's event, owner, and state under lock. Keep each inventory write transaction scoped to one event.
- Obtain fresh authoritative data after locking. Prefer the locked load as the first managed entity load. Refresh any entity already present in the JPA persistence context under the appropriate lock. Run fresh aggregate queries and avoid calculating inventory from preloaded entity collections.
- Capture fresh server time after acquiring the required locks, normalize it to microsecond precision, and use the same value for eligibility, inventory predicates, and action timestamps. A lock wait can cross the event start or hold expiry boundary.
- Keep Redis and RabbitMQ network operations outside booking transactions. A successful database commit determines the outcome even if the client loses the response.

## Reservation and capacity operations

| Operation | Decision under lock |
|---|---|
| Create reservation | Reject at or after event start. Sum CONFIRMED quantities as sold and PENDING quantities with `expiresAt > serverTime` as held. Check remaining stock and the owner's combined purchased and active held quantity for the event. Insert the PENDING reservation with the current quoted unit price and the five-minute deadline. |
| Cancel | Verify ownership. Replay successful cancellation for CANCELLED. Return 409 for CONFIRMED or effectively EXPIRED. Otherwise set CANCELLED with the action timestamp. |
| Expire | Transition only PENDING reservations at or after their deadline. Overdue holds are already excluded from inventory and user-limit queries. The transition persists the terminal state without adjusting counters. |
| Update capacity | Under the same event lock, reject capacity below current sold plus active held quantity. |

```mermaid
sequenceDiagram
    participant A as First request
    participant B as Concurrent request
    participant DB as PostgreSQL
    A->>DB: Lock event row
    B->>DB: Wait for event row
    A->>DB: Recount inventory and user allocation
    A->>DB: Insert last eligible hold and commit
    DB-->>B: Lock granted
    B->>DB: Recount using committed state and fresh time
    DB-->>B: Stock or user allowance exhausted
```

The same ordering applies to the race between an ADMIN capacity update and a booking request. The second writer observes the first writer's committed result. If the first transaction rolls back, its changes do not affect the second decision.

The expiry scheduler selects a bounded batch of candidate IDs without locking reservation rows during discovery. Invoke a separate transactional service or transaction template for each candidate. Acquire locks in the standard order, recheck state and time, and skip candidates that no longer qualify. A transient failure leaves the candidate eligible for a later poll. A rejected payment or cancellation on an overdue PENDING hold leaves the persisted EXPIRED transition to the scheduler.

## Payment and ticket issuance

Verify ownership before returning or mutating booking data. Replay an owned CONFIRMED reservation from immutable confirmation data before applying expiry rules for first-time payment. For an active PENDING hold, set CONFIRMED, issue exactly the reserved number of tickets, and insert one outbox record atomically. Return success only after commit. The event may have started during an otherwise active hold.

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Booking service
    participant DB as PostgreSQL
    C->>S: Confirm or retry payment
    S->>DB: Lock event, then reservation
    S->>DB: Re-read owner and state
    S->>S: Check owner and take fresh time
    alt Already confirmed
        S->>DB: Read immutable confirmation and ticket IDs
        S-->>C: Replay successful response
    else Active pending
        S->>DB: Confirm, insert tickets and outbox, commit
        S-->>C: Successful response
    else Cancelled or expired
        S->>DB: End without writes
        S-->>C: Booking conflict
    end
```

If cancellation wins, the payment is rejected. If payment wins, cancellation returns 409. If payment obtains its locks at or after the original deadline, first-time confirmation fails. A concurrent payment retry sees the committed result and issues no additional tickets.

## Rollback and contention

Check business eligibility before mutating managed entities. Returning an error value after mutation may still commit, so enforce rollback through an exception that escapes the transactional boundary, with explicit rollback configuration when needed. Map failures to HTTP outside that boundary. A failed confirmation rolls back its state change, tickets, and outbox together.

Use the same lock order across writers and a bounded database lock timeout. On lock timeout or deadlock, roll back the whole attempt and return a retryable contention error. Scheduler work waits until a later poll. Do not automatically retry reservation creation after an ambiguous response. A payment retry by reservation ID safely replays a committed confirmation.

## Outbox relay and consumer delivery

The single-instance deployment runs a sequential relay with no overlapping polls. Read a bounded batch of committed unpublished records. Publish outside the booking transaction using the stable `message_id`, publisher confirms, and mandatory routing. After positive confirmation and successful routing, mark the row published in a separate short transaction. For returns, negative confirms, timeouts, or a failed mark-published commit, leave the row pending for a later poll. A crash after publication can cause duplicate delivery with the same message ID.

The consumer uses manual acknowledgement and an atomic insert into `processed_messages` by message ID. Commit before logging. Only the transaction that inserts a new record attempts the simulated log, then ACKs. An already committed message is ACKed without logging. The processing record is authoritative and a crash after commit can omit the log.

For transient processing failure before commit, roll back and use bounded retries with backoff. Keep the delivery unacknowledged during those attempts. After exhaustion, or on an invalid message, reject or NACK with `requeue=false` and route to a dead-letter queue for diagnosis and controlled replay. Preserve the original message ID during replay. Broker redelivery after connection loss remains safe. Avoid an immediate `requeue=true` failure loop. A logging failure after the processing commit is diagnostic and does not trigger repeat processing.

## Cache invalidation after commit

Evict affected event detail and list entries only after a successful commit, including after expiry processing. Confirmation leaves remaining inventory unchanged but **must invalidate cached responses that expose sold or reserved quantities**. A failed eviction can leave a short-lived public snapshot. Redis failures do not roll back committed bookings, and booking decisions always use PostgreSQL.

## Operational defaults

| Setting | Default |
|---|---|
| Reservation duration | 5 minutes |
| Expiry scheduler interval and batch size | 10 seconds, 100 |
| Outbox polling interval and batch size | 2 seconds, 100 |
| PostgreSQL lock timeout | 3 seconds |
| Redis response cache TTL | At most 30 seconds |
| Assessment deployment | One backend instance |

Externalize intervals, batch sizes, lock timeout, cache TTL, and deployment settings through application or deployment configuration as appropriate. Externalize the reservation duration with a five-minute default and validate that it matches the approved policy and schema constraint. Changing that policy requires coordinated approval and a schema change. Configure the consumer retry budget and backoff with finite bounds.

**Traceability:** FR-03, FR-05–12; BR-01–08, BR-11–12, BR-15–16; AC-04, AC-07–14, AC-19–20, AC-22–23.
