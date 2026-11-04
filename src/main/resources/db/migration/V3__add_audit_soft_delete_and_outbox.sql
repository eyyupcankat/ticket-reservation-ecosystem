-- Flyway Migration V3: Add Audit, Soft Delete Columns, and Transactional Outbox Schema

-- 1. Add Auditing (created_by, last_modified_by) and Soft Delete (is_deleted) Columns to Existing Tables

-- USERS Table
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS last_modified_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

-- VENUES Table
ALTER TABLE venues
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS last_modified_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

-- EVENTS Table
ALTER TABLE events
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS last_modified_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

-- SEATS Table
ALTER TABLE seats
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS last_modified_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

-- TICKETS Table
ALTER TABLE tickets
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS last_modified_by VARCHAR(255) DEFAULT 'SYSTEM',
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

-- 2. Create OUTBOX_EVENTS Table (Transactional Outbox Pattern for Dual-Write Safety)
CREATE TABLE IF NOT EXISTS outbox_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type VARCHAR(50) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload_json TEXT NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Index for Outbox Poller Scheduler:
-- Optimizes: SELECT * FROM outbox_events WHERE status = 'PENDING' ORDER BY created_at ASC
CREATE INDEX IF NOT EXISTS idx_outbox_events_status_created ON outbox_events(status, created_at);

-- Index for searching outbox events by aggregate (e.g., tracking events for a specific ticket)
CREATE INDEX IF NOT EXISTS idx_outbox_events_aggregate ON outbox_events(aggregate_type, aggregate_id);
