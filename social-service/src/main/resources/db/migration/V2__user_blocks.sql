CREATE TABLE user_blocks (
    id UUID PRIMARY KEY,
    version BIGINT,
    blocker_uuid UUID NOT NULL,
    blocked_uuid UUID NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_user_blocks_blocker_blocked UNIQUE (blocker_uuid, blocked_uuid),
    CONSTRAINT chk_user_blocks_not_self CHECK (blocker_uuid <> blocked_uuid)
);

CREATE INDEX idx_user_blocks_blocker ON user_blocks(blocker_uuid);
CREATE INDEX idx_user_blocks_blocked ON user_blocks(blocked_uuid);
CREATE INDEX idx_user_blocks_created ON user_blocks(created_at DESC);

-- Carry over blocks from the legacy friendship-based representation.
INSERT INTO user_blocks (id, version, blocker_uuid, blocked_uuid, created_at)
SELECT gen_random_uuid(), NULL, user_uuid, friend_uuid, COALESCE(created_at, NOW())
FROM friendships
WHERE status = 'BLOCKED'
ON CONFLICT (blocker_uuid, blocked_uuid) DO NOTHING;

DELETE FROM friendships WHERE status = 'BLOCKED';
