-- Flyway Migration V9: Add seat lock fields and composite index for timeout polling
-- Bu migrasyon, koltuk rezervasyon motorunun 10 dakikalık geçici kilit (hold lock)
-- mekanizmasını desteklemek amacıyla locked_by ve lock_expires_at kolonlarını ekler.

ALTER TABLE seats ADD COLUMN locked_by UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE seats ADD COLUMN lock_expires_at TIMESTAMP WITH TIME ZONE;

-- Zaman aşımına uğrayan kilitleri periyodik olarak sorgulayan SeatLockExpirationScheduler
-- poller sorgularını (WHERE status = 'LOCKED' AND lock_expires_at < CURRENT_TIMESTAMP)
-- optimize etmek için composite index tanımlanır.
CREATE INDEX idx_seats_status_lock_expires ON seats(status, lock_expires_at);
