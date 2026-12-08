CREATE TABLE bookings(
    id uuid PRIMARY KEY,
    event_id text NOT NULL,
    seats integer NOT NULL CHECK(seats > 0),
    customer_email text NOT NULL,
    status text NOT NULL CHECK(status IN ('HELD', 'PAYMENT_PENDING', 'CONFIRMED', 'EXPIRED', 'CANCELLED')),
    created_at timestamptz NOT NULL,
    held_until timestamptz NOT NULL,
    amount_minor bigint NULL CHECK(amount_minor > 0),
    currency text NULL CHECK(currency ~ '^[A-Z]{3}$'),
    gateway_ref text NULL

);

CREATE TABLE idempotency_keys(
    idempotency_key varchar(64) PRIMARY KEY,
    booking_id uuid NOT NULL,
    amount_minor bigint NOT NULL CHECK(amount_minor > 0),
    currency text NOT NULL CHECK(currency ~ '^[A-Z]{3}$'),
    payment_id uuid NOT NULL,
    state text NOT NULL CHECK(state IN ('IN_PROGRESS', 'RETRYABLE', 'COMPLETED')),
    response_status integer NULL,
    response_body text NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT completed_has_response CHECK (
        (state='COMPLETED') = (response_status IS NOT NULL AND response_body IS NOT NULL)
    )
);

CREATE TABLE processed_events(
    event_id text PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);

