-- Flyway Migration V11: Enhance OUTBOX_EVENTS Table for Priority-Aware & Backoff-Capable Poller
-- Stage 6.3: Transactional Outbox Pattern & Kafka Producer
--
-- Mimari Amaç:
-- 1. Head-of-Line Blocking Önleme: 'priority' kolonu ile OTP gibi yüksek öncelikli kritik olayların
--    (örn. priority = 10) standart bilet bildirimlerinin (priority = 0) önüne geçerek anında iletilmesi.
-- 2. Exponential Backoff & Dayanıklılık: 'retry_count', 'next_retry_at' ve 'last_error' kolonları ile
--    geçici Kafka/ağ kesintilerinde artan bekleme süreleriyle yeniden deneme ve maksimum deneme
--    aşıldığında FAILED statüsüne geçişin izlenmesi.
-- 3. Gözlemlenebilirlik: 'processed_at' kolonu ile olayın Kafka'ya başarıyla teslim edildiği UTC anın kaydedilmesi.
-- 4. Sorgu Performansı: Poller sorgusunun (WHERE status = ? AND (next_retry_at IS NULL OR next_retry_at <= ?)
--    ORDER BY priority DESC, created_at ASC) indeks üzerinden yüksek hızla çalışması için composite indeks.

ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS priority INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS retry_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS next_retry_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS last_error TEXT,
    ADD COLUMN IF NOT EXISTS processed_at TIMESTAMP WITH TIME ZONE;

-- Outbox Poller için birleşik indeks:
-- Önce statü ve yeniden deneme zamanına göre filtreler, ardından yüksek öncelikten düşüğe ve FIFO sırasıyla tarar.
CREATE INDEX IF NOT EXISTS idx_outbox_status_next_retry_priority_created_at
    ON outbox_events (status, next_retry_at, priority DESC, created_at ASC);
