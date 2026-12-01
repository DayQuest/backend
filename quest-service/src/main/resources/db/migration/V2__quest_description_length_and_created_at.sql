-- CreateQuestDTO allows descriptions up to 1000 chars; the column was 255,
-- so longer suggestions failed with a 500.
ALTER TABLE quest ALTER COLUMN description TYPE VARCHAR(1000);

-- created_at was never set by the entity before (now @PrePersist); give old
-- rows a value so "newest first" ordering is stable.
UPDATE quest SET created_at = NOW() WHERE created_at IS NULL;

-- Pending-review lookups for the moderation dashboard.
CREATE INDEX IF NOT EXISTS idx_quest_active_deleted_created ON quest(active, deleted, created_at);
