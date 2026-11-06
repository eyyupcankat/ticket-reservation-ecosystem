-- Migration V4: Add capacity column to venues table
ALTER TABLE venues ADD COLUMN IF NOT EXISTS capacity INTEGER;

