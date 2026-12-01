CREATE TABLE beta_keys (
    id UUID PRIMARY KEY,
    key_code VARCHAR(32) NOT NULL UNIQUE,
    label VARCHAR(255),
    max_uses INT NOT NULL DEFAULT 1,
    use_count INT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMP
);

CREATE TABLE beta_key_redemptions (
    id UUID PRIMARY KEY,
    beta_key_id UUID NOT NULL,
    user_id UUID NOT NULL,
    redeemed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_beta_key_redemptions_key FOREIGN KEY (beta_key_id) REFERENCES beta_keys(id) ON DELETE CASCADE,
    CONSTRAINT fk_beta_key_redemptions_user FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE,
    CONSTRAINT uk_beta_key_redemption_key_user UNIQUE (beta_key_id, user_id)
);

CREATE INDEX idx_beta_keys_code ON beta_keys(key_code);
CREATE INDEX idx_beta_keys_active ON beta_keys(active);
CREATE INDEX idx_beta_key_redemptions_key ON beta_key_redemptions(beta_key_id);
