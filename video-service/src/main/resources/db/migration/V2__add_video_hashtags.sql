CREATE TABLE video_hashtags (
    video_uuid UUID NOT NULL,
    hashtag VARCHAR(64) NOT NULL,
    PRIMARY KEY (video_uuid, hashtag),
    CONSTRAINT fk_video_hashtags_video FOREIGN KEY (video_uuid) REFERENCES videos(uuid) ON DELETE CASCADE
);

CREATE INDEX idx_video_hashtags_tag ON video_hashtags(hashtag);
