# Database Design

**Status: Approved.** Tixora uses exactly five application tables. Flyway owns the schema, and Hibernate uses `ddl-auto: validate`.

```mermaid
erDiagram
    EVENTS ||--o{ RESERVATIONS : has
    RESERVATIONS ||--o{ TICKETS : issues
    RESERVATIONS ||--o| BOOKING_OUTBOX : emits
    BOOKING_OUTBOX ||..o| PROCESSED_MESSAGES : "correlates by message ID"
```

The final edge is a logical correlation without a foreign key. A confirmed reservation is the booking. Its timestamps, quoted unit price, quantity, and issued ticket IDs support payment replay without a separate payment table. Ownership uses the validated Keycloak subject from the configured issuer. The application stores no user credentials.

## Table definitions and Java mappings

All columns are `NOT NULL` with no database default unless specified. The application supplies timestamps and UUIDs. PK and UNIQUE constraints provide their own indexes.

| Table | Columns with PostgreSQL type and Java mapping | Keys and row constraints |
|---|---|---|
| `events` | `id bigint → Long`; `name varchar(200)`, `description varchar(2000)`, `location varchar(255) → String`; `starts_at`, `created_at`, `updated_at timestamptz → Instant`; `ticket_price_vnd numeric(19,0) → BigDecimal`; `version bigint` for JPA edit checks, `total_capacity integer → Integer` | Identity PK on `id`. Text fields must be nonblank, price positive and finite, capacity positive. Require `updated_at >= created_at`. |
| `reservations` | `id uuid → UUID`; `event_id bigint → Long`; `owner_sub text → String`; `quantity smallint → Short`; `unit_price_vnd numeric(19,0) → BigDecimal`; `status varchar(10) → ReservationStatus` by name, default PENDING; `created_at`, `expires_at`, `confirmed_at`, `cancelled_at timestamptz → Instant`, with the last two nullable | PK on `id`. FK to `events.id` with ON DELETE RESTRICT. Nonempty owner, quantity 1–4, positive finite price, status in PENDING/CONFIRMED/CANCELLED/EXPIRED. State and timestamp checks below. |
| `tickets` | `id uuid`, `reservation_id uuid → UUID`; `ordinal smallint → Short` | PK on `id`. FK to `reservations.id` with ON DELETE RESTRICT. Ordinal 1–4. UNIQUE `(reservation_id, ordinal)`. |
| `booking_outbox` | `message_id uuid`, `reservation_id uuid → UUID`; `created_at timestamptz → Instant`; nullable `published_at timestamptz → Instant` | PK on `message_id`. UNIQUE `reservation_id`, FK to `reservations.id` with ON DELETE RESTRICT. |
| `processed_messages` | `message_id uuid → UUID`; `processed_at timestamptz → Instant` | PK on `message_id`. No FK. The record is the authoritative evidence of processing. |

### Time and money

- Require `expires_at = created_at + interval '5 minutes'`. Require `confirmed_at` exactly for CONFIRMED and `cancelled_at` exactly for CANCELLED. Any terminal action timestamp present must be in `[created_at, expires_at)`. Use explicit null checks in the constraints. EXPIRED needs no second deadline column.
- Use `Instant` and normalize to microseconds where necessary before comparisons and writes. Use ISO 8601 UTC for API timestamps. Interpret event input and display with explicit `Asia/Ho_Chi_Minh` conversion.
- Validate prices before persistence. Parse exact decimal input, reject invalid and non-finite values, require scale zero without rounding (for example, `setScale(0, UNNECESSARY)`), then enforce the positive 19-digit range. PostgreSQL checks the stored positive finite amount, including explicit rejection of NaN. Column scale alone may round a fractional input before checks.
- Snapshot price when reserving. Event price changes affect new holds only. Compute totals with `BigDecimal` since a total can exceed 19 digits. The API contract must preserve exact values in JavaScript, with decimal strings as the proposed representation.

## Required indexes

| Table | Index beyond PK and UNIQUE |
|---|---|
| `events` | `(starts_at, id)` for default ordering |
| `reservations` | `(event_id, status, expires_at)` for inventory; `(event_id, owner_sub, status, expires_at)` for the cap; `(owner_sub, confirmed_at)` for purchase history; partial `(expires_at) WHERE status = 'PENDING'` for expiry discovery |
| `booking_outbox` | Partial `(created_at, message_id) WHERE published_at IS NULL` for relay polling |
| `tickets`, `processed_messages` | None initially |

## Transaction-enforced invariants

- Flyway V2 checks existing tickets and rejects inconsistent history before installing triggers. Ticket inserts and changes to reservation or ordinal lock the parent and require CONFIRMED with ordinal at most quantity. Confirmed status and quantity are immutable. Flush the confirmation before inserting tickets in the same transaction.
- PostgreSQL checks row shape and references. Application services enforce state transitions, ownership, cross-row totals, exact ticket count, and atomic confirmation with one outbox record. Assign all historical associations without cascade removal.
- Sold is the sum of CONFIRMED quantities. Held is the sum of PENDING quantities with `expires_at > serverTime`. Remaining is capacity minus sold and held. Apply the same sums per owner and event for the four-ticket cap. An overdue PENDING reservation stops counting regardless of scheduler lag.
- Run inventory mutations at READ COMMITTED. Acquire the event row lock first and the reservation row lock second when needed. Read authoritative state again and take fresh server time after obtaining the relevant locks. Use one time value for each decision. Check event start for new holds only. Existing holds keep their deadline.
- Confirm and insert tickets and publication intent in one transaction. A repeated payment returns the immutable confirmation result. My Tickets joins to current event name, date, and location while preserving purchase data. The consumer uses an atomic insert by message ID to deduplicate delivery.

**Traceability:** FR-03–12, BR-01–12 / AC-03–15 and the hold cutoff and purchase history scenarios in AC-19–20.
