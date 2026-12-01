ALTER TABLE user_data
    ADD COLUMN terms_version VARCHAR(32),
    ADD COLUMN terms_accepted_at TIMESTAMP,
    ADD COLUMN terms_accepted_ip VARCHAR(64);
