-- Flyway Migration V7: Add event_reports table for Community-Driven Fraud & Security Reporting
-- Supports automated suspension when pending reports cross the critical threshold (e.g., >= 5)

CREATE TABLE event_reports (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL REFERENCES events(id),
    reporter_id UUID NOT NULL REFERENCES users(id),
    reason VARCHAR(50) NOT NULL,
    description TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    created_by VARCHAR(255),
    last_modified_by VARCHAR(255),
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_event_reporter UNIQUE (event_id, reporter_id)
);

CREATE INDEX idx_event_reports_event_status ON event_reports (event_id, status);
