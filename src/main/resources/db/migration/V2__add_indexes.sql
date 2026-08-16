-- Flyway Migration V2: Add Database Indexes for Performance Optimization

-- 1. Seats Table Indexes
-- Optimizes querying available/locked seats for a specific event:
-- SELECT * FROM seats WHERE event_id = ? AND status = 'AVAILABLE'
CREATE INDEX IF NOT EXISTS idx_seats_event_status ON seats(event_id, status);

-- Optimizes locking or searching a specific seat code within an event:
-- SELECT * FROM seats WHERE event_id = ? AND seat_code = ?
CREATE UNIQUE INDEX IF NOT EXISTS idx_seats_event_code ON seats(event_id, seat_code);

-- 2. Events Table Indexes
-- Optimizes homepage listing of upcoming published events:
-- SELECT * FROM events WHERE status = 'PUBLISHED' ORDER BY date ASC
CREATE INDEX IF NOT EXISTS idx_events_status_date ON events(status, date);

-- Optimizes organizer dashboard querying their events:
-- SELECT * FROM events WHERE user_id = ?
CREATE INDEX IF NOT EXISTS idx_events_user_id ON events(user_id);

-- Optimizes querying active events at a specific venue:
-- SELECT * FROM events WHERE venue_id = ? AND status = 'PUBLISHED'
CREATE INDEX IF NOT EXISTS idx_events_venue_status ON events(venue_id, status);

-- 3. Tickets Table Indexes
-- Optimizes 'My Tickets' user screen:
-- SELECT * FROM tickets WHERE user_id = ?
CREATE INDEX IF NOT EXISTS idx_tickets_user_id ON tickets(user_id);

-- Optimizes organizer dashboard ticket reports:
-- SELECT * FROM tickets WHERE event_id = ? AND status = ?
CREATE INDEX IF NOT EXISTS idx_tickets_event_status ON tickets(event_id, status);

-- 4. Users Table Indexes
-- Optimizes admin panel filtering for unverified organizers or roles:
-- SELECT * FROM users WHERE role = ? AND is_verified = ?
CREATE INDEX IF NOT EXISTS idx_users_role_verified ON users(role, is_verified);
