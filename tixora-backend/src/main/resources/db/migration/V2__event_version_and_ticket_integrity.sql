ALTER TABLE events ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

-- Fail the migration rather than silently modifying historical purchases.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM tickets t JOIN reservations r ON r.id = t.reservation_id
        WHERE r.status <> 'CONFIRMED' OR t.ordinal > r.quantity
    ) THEN
        RAISE EXCEPTION 'Existing tickets conflict with reservation status or quantity';
    END IF;
END $$;

CREATE FUNCTION validate_ticket_reservation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    parent reservations%ROWTYPE;
BEGIN
    SELECT * INTO parent FROM reservations WHERE id = NEW.reservation_id FOR UPDATE;
    -- The foreign key handles missing reservations.
    IF FOUND AND (parent.status <> 'CONFIRMED' OR NEW.ordinal > parent.quantity) THEN
        RAISE EXCEPTION 'Ticket requires a confirmed reservation with sufficient quantity'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER tickets_validate_reservation
BEFORE INSERT OR UPDATE OF reservation_id, ordinal ON tickets
FOR EACH ROW EXECUTE FUNCTION validate_ticket_reservation();

CREATE FUNCTION protect_confirmed_allocation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status = 'CONFIRMED' AND
       (NEW.status <> OLD.status OR NEW.quantity <> OLD.quantity) THEN
        RAISE EXCEPTION 'Confirmed reservation status and quantity are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER reservations_protect_confirmation
BEFORE UPDATE OF status, quantity ON reservations
FOR EACH ROW EXECUTE FUNCTION protect_confirmed_allocation();
