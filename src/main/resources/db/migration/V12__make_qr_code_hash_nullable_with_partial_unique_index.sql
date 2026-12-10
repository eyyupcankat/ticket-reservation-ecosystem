-- Flyway Migration V12: Make tickets.qr_code_hash nullable with Partial Unique Index
--
-- Mimari Gerekçe (Aşama 6.5a - 3 Fazlı Satın Alma Saga'sı):
--   Faz 1'de ödeme henüz alınmadan önce PENDING statüsünde bir bilet kaydı oluşturulur.
--   Ödenmemiş veya yarıda kalmış PENDING biletlerin geçerli bir QR kod hash'i taşımaması
--   ve placeholder değerlerde tekillik çakışması yaşamaması için qr_code_hash yalnızca
--   Faz 3a'da ödeme onaylandıktan sonra kriptografik olarak üretilir.
--   Partial Unique Index (WHERE qr_code_hash IS NOT NULL), NULL değerlere izin verirken
--   üretilmiş tüm QR kod hash'lerinin küresel benzersizliğini veritabanı seviyesinde garanti eder.

-- 1. tickets.qr_code_hash kolonundaki NOT NULL kısıtını kaldır
ALTER TABLE tickets ALTER COLUMN qr_code_hash DROP NOT NULL;

-- 2. tickets(qr_code_hash) üzerindeki mevcut global UNIQUE kısıtını güvenli şekilde kaldır
--    Hem PostgreSQL varsayılan adını (tickets_qr_code_hash_key) hem de olası özel adları kapsar.
ALTER TABLE tickets DROP CONSTRAINT IF EXISTS tickets_qr_code_hash_key;

DO $$
DECLARE
    constraint_rec RECORD;
BEGIN
    FOR constraint_rec IN
        SELECT con.conname
        FROM pg_constraint con
        JOIN pg_class rel ON rel.oid = con.conrelid
        JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
        JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = ANY(con.conkey)
        WHERE rel.relname = 'tickets'
          AND nsp.nspname = current_schema()
          AND con.contype = 'u'
          AND array_length(con.conkey, 1) = 1
          AND att.attname = 'qr_code_hash'
    LOOP
        EXECUTE format('ALTER TABLE tickets DROP CONSTRAINT IF EXISTS %I', constraint_rec.conname);
    END LOOP;
END $$;

-- 3. NULL olmayan tüm qr_code_hash değerleri için Partial Unique Index oluştur
CREATE UNIQUE INDEX IF NOT EXISTS uk_tickets_qr_code_hash
    ON tickets (qr_code_hash)
    WHERE qr_code_hash IS NOT NULL;
