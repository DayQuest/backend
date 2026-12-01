ALTER TABLE user_data
    ADD COLUMN two_factor_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN two_factor_method VARCHAR(16) NOT NULL DEFAULT 'NONE',
    ADD COLUMN two_factor_secret VARCHAR(512);

CREATE TABLE two_factor_recovery_codes (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    code_hash VARCHAR(255) NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    used_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_two_factor_recovery_user FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE
);

CREATE TABLE two_factor_challenges (
    id UUID PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    user_id UUID NOT NULL,
    purpose VARCHAR(16) NOT NULL,
    method VARCHAR(16) NOT NULL,
    code_hash VARCHAR(255),
    expires_at TIMESTAMP NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 5,
    resend_count INT NOT NULL DEFAULT 0,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_two_factor_challenge_user FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE
);

CREATE INDEX idx_two_factor_recovery_user ON two_factor_recovery_codes(user_id);
CREATE INDEX idx_two_factor_challenges_user_purpose ON two_factor_challenges(user_id, purpose, used);
