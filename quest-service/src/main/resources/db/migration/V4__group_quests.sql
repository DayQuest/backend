-- Group quest pool and the one quest per group per day.
-- Kept apart from the public quest table so group quests never reach the
-- public pool, the moderation queue or /top, /random, /daily.

CREATE TABLE group_quest (
    uuid UUID PRIMARY KEY,
    group_uuid UUID NOT NULL,
    creator_uuid UUID NOT NULL,
    creator_username VARCHAR(255),
    title VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    created_at TIMESTAMP NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_at TIMESTAMP
);

CREATE INDEX idx_group_quest_group ON group_quest(group_uuid, deleted);

CREATE TABLE group_daily_quest (
    id UUID PRIMARY KEY,
    group_uuid UUID NOT NULL,
    group_quest_uuid UUID NOT NULL,
    assigned_date DATE NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_group_daily_quest_group_date UNIQUE (group_uuid, assigned_date)
);

CREATE INDEX idx_group_daily_quest_group_date ON group_daily_quest(group_uuid, assigned_date DESC);
