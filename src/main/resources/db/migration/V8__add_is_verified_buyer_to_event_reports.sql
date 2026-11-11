-- Flyway Migration V8: Add is_verified_buyer to event_reports for Anti-Sybil Defense

ALTER TABLE event_reports
    ADD COLUMN is_verified_buyer BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_event_reports_event_status_buyer ON event_reports (event_id, status, is_verified_buyer);

