-- Flyway Migration V6: Add end_date to events table for Interval Overlap Scheduling
-- Extends events schema with mandatory end_date and performance index

ALTER TABLE events
    ADD COLUMN IF NOT EXISTS end_date TIMESTAMP WITH TIME ZONE;

-- Seed existing events with a default duration of 3 hours
UPDATE events
SET end_date = date + INTERVAL '3 hours'
WHERE end_date IS NULL;

-- Enforce NOT NULL constraint
ALTER TABLE events
    ALTER COLUMN end_date SET NOT NULL;

-- Index for Zero-Conflict Scheduling Overlap Query:
-- Optimizes: SELECT COUNT(e) > 0 FROM events e WHERE e.venue_id = ? AND e.is_deleted = false AND e.status != 'CANCELLED' AND (e.date < ? AND e.end_date > ?)
CREATE INDEX IF NOT EXISTS idx_events_venue_schedule
    ON events(venue_id, date, end_date)
    WHERE is_deleted = false AND status != 'CANCELLED';

