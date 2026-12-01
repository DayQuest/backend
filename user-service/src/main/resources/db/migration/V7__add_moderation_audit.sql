ALTER TABLE user_data
    ADD COLUMN punishment_updated_at TIMESTAMP,
    ADD COLUMN punishment_updated_by UUID;
