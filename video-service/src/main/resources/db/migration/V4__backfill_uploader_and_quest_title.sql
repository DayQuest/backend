-- Uploads never stored the uploader's username or the quest title, so every feed
-- item showed "@Unknown" and no quest line. New uploads store both; this fills in
-- the old rows. Usernames cannot change after registration, so the copy stays right.
-- Guarded: per-service test databases do not have the other schemas.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'user_schema' AND table_name = 'user_data') THEN
        UPDATE video_schema.videos v
        SET uploader_username = u.username
        FROM user_schema.user_data u
        WHERE v.user_uuid = u.uuid
          AND (v.uploader_username IS NULL OR v.uploader_username = '');
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.tables
               WHERE table_schema = 'quest_schema' AND table_name = 'quest') THEN
        UPDATE video_schema.videos v
        SET quest_title = q.title
        FROM quest_schema.quest q
        WHERE v.quest_uuid = q.uuid
          AND (v.quest_title IS NULL OR v.quest_title = '');
    END IF;
END $$;
