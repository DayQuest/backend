-- Videos uploaded for a friend group's quest stay inside the group.
-- NULL = public video; every public listing filters on group_uuid IS NULL.
ALTER TABLE videos ADD COLUMN group_uuid UUID NULL;

CREATE INDEX idx_video_group_created ON videos(group_uuid, created_at DESC) WHERE group_uuid IS NOT NULL;
