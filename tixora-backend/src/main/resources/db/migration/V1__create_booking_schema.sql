CREATE TABLE events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    location VARCHAR(255) NOT NULL,
    starts_at TIMESTAMPTZ(6) NOT NULL,
    created_at TIMESTAMPTZ(6) NOT NULL,
    updated_at TIMESTAMPTZ(6) NOT NULL,
    ticket_price_vnd NUMERIC(19,0) NOT NULL,
    total_capacity INTEGER NOT NULL,
    CONSTRAINT events_nonblank_text CHECK (
        name ~ '[^[:space:]]' AND description ~ '[^[:space:]]' AND location ~ '[^[:space:]]'
    ),
    CONSTRAINT events_valid_price CHECK (ticket_price_vnd > 0 AND ticket_price_vnd < 'Infinity'::numeric),
    CONSTRAINT events_positive_capacity CHECK (total_capacity > 0),
    CONSTRAINT events_timestamp_order CHECK (updated_at >= created_at)
);

CREATE TABLE reservations (
    id UUID PRIMARY KEY,
    event_id BIGINT NOT NULL REFERENCES events (id) ON DELETE RESTRICT,
    owner_sub TEXT NOT NULL,
    quantity SMALLINT NOT NULL,
    unit_price_vnd NUMERIC(19,0) NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ(6) NOT NULL,
    expires_at TIMESTAMPTZ(6) NOT NULL,
    confirmed_at TIMESTAMPTZ(6),
    cancelled_at TIMESTAMPTZ(6),
    CONSTRAINT reservations_nonempty_owner CHECK (owner_sub <> ''),
    CONSTRAINT reservations_quantity_range CHECK (quantity BETWEEN 1 AND 4),
    CONSTRAINT reservations_valid_price CHECK (unit_price_vnd > 0 AND unit_price_vnd < 'Infinity'::numeric),
    CONSTRAINT reservations_valid_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT reservations_exact_duration CHECK (expires_at = created_at + INTERVAL '5 minutes'),
    CONSTRAINT reservations_confirmation_timestamp CHECK (
        (status = 'CONFIRMED') = (confirmed_at IS NOT NULL)
        AND (confirmed_at IS NULL OR (confirmed_at >= created_at AND confirmed_at < expires_at))
    ),
    CONSTRAINT reservations_cancellation_timestamp CHECK (
        (status = 'CANCELLED') = (cancelled_at IS NOT NULL)
        AND (cancelled_at IS NULL OR (cancelled_at >= created_at AND cancelled_at < expires_at))
    )
);

CREATE TABLE tickets (
    id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL REFERENCES reservations (id) ON DELETE RESTRICT,
    ordinal SMALLINT NOT NULL,
    CONSTRAINT tickets_unique_position UNIQUE (reservation_id, ordinal),
    CONSTRAINT tickets_ordinal_range CHECK (ordinal BETWEEN 1 AND 4)
);

CREATE TABLE booking_outbox (
    message_id UUID PRIMARY KEY,
    reservation_id UUID NOT NULL REFERENCES reservations (id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ(6) NOT NULL,
    published_at TIMESTAMPTZ(6),
    CONSTRAINT booking_outbox_unique_reservation UNIQUE (reservation_id)
);

CREATE TABLE processed_messages (
    message_id UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ(6) NOT NULL
);

CREATE INDEX events_starts_at_id_idx ON events (starts_at, id);
CREATE INDEX reservations_inventory_idx ON reservations (event_id, status, expires_at);
CREATE INDEX reservations_owner_allocation_idx ON reservations (event_id, owner_sub, status, expires_at);
CREATE INDEX reservations_owner_history_idx ON reservations (owner_sub, confirmed_at);
CREATE INDEX reservations_pending_expiry_idx ON reservations (expires_at) WHERE status = 'PENDING';
CREATE INDEX booking_outbox_unpublished_idx ON booking_outbox (created_at, message_id) WHERE published_at IS NULL;
