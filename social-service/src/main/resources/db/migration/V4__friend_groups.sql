-- Friend groups: small invite-only groups of friends that share a quest pool
-- (quest-service) and a private video feed (video-service).

CREATE TABLE friend_groups (
    id UUID PRIMARY KEY,
    version BIGINT,
    name VARCHAR(60) NOT NULL,
    description VARCHAR(300),
    owner_uuid UUID NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE INDEX idx_friend_groups_owner ON friend_groups(owner_uuid);

CREATE TABLE group_members (
    id UUID PRIMARY KEY,
    group_id UUID NOT NULL REFERENCES friend_groups(id) ON DELETE CASCADE,
    user_uuid UUID NOT NULL,
    role VARCHAR(16) NOT NULL,
    joined_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_group_members_group_user UNIQUE (group_id, user_uuid)
);

CREATE INDEX idx_group_members_user ON group_members(user_uuid);

CREATE TABLE group_invites (
    id UUID PRIMARY KEY,
    group_id UUID NOT NULL REFERENCES friend_groups(id) ON DELETE CASCADE,
    inviter_uuid UUID NOT NULL,
    invitee_uuid UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_group_invites_group_invitee UNIQUE (group_id, invitee_uuid)
);

CREATE INDEX idx_group_invites_invitee_status ON group_invites(invitee_uuid, status);
