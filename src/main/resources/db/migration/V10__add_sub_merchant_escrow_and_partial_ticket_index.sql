-- Stage 6.2: Sub-merchant (Iyzico Marketplace) KYC fields, Escrow payout tracking on tickets,
-- and partial unique index on active tickets per seat (allowing re-purchase after refund/cancellation).

ALTER TABLE users
    ADD COLUMN sub_merchant_key VARCHAR(255) UNIQUE,
    ADD COLUMN sub_merchant_type VARCHAR(30),
    ADD COLUMN identity_masked VARCHAR(20),
    ADD COLUMN iban_masked VARCHAR(34),
    ADD COLUMN is_payout_frozen BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE tickets
    ADD COLUMN payment_item_trans_id VARCHAR(255),
    ADD COLUMN payout_status VARCHAR(30) NOT NULL DEFAULT 'HELD',
    ADD COLUMN platform_commission NUMERIC(19, 2),
    ADD COLUMN organizer_net_amount NUMERIC(19, 2),
    ADD COLUMN escrow_approved_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN used_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE tickets DROP CONSTRAINT IF EXISTS tickets_seat_id_key;

CREATE UNIQUE INDEX uk_tickets_active_seat
    ON tickets (seat_id)
    WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false;

CREATE INDEX idx_tickets_payout_status_event ON tickets (payout_status, event_id);
CREATE INDEX idx_users_payout_frozen ON users (is_payout_frozen);
