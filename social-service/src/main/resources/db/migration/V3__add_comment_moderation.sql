ALTER TABLE comments
    ADD COLUMN moderated_by_uuid UUID,
    ADD COLUMN moderation_reason VARCHAR(500),
    ADD COLUMN moderated_at TIMESTAMP;
