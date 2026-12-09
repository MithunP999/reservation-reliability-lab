ALTER TABLE bookings ADD COLUMN claimed_by uuid NULL;

ALTER TABLE bookings ADD CONSTRAINT claimed_only_while_paying
    CHECK (claimed_by IS NULL OR status IN ('PAYMENT_PENDING', 'CONFIRMED'));

