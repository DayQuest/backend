-- Account deletion must remove every row owned by (or pointing at) the deleted user.
-- The previous constraints blocked deletion for users with follows, referrals or badges.

ALTER TABLE follow DROP CONSTRAINT fk_follow_user;
ALTER TABLE follow ADD CONSTRAINT fk_follow_user
    FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE follow DROP CONSTRAINT fk_follow_followed;
ALTER TABLE follow ADD CONSTRAINT fk_follow_followed
    FOREIGN KEY (followed_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE user_badge DROP CONSTRAINT fk_user_badge_user;
ALTER TABLE user_badge ADD CONSTRAINT fk_user_badge_user
    FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE user_done_quest DROP CONSTRAINT fk_user_done_quest_user;
ALTER TABLE user_done_quest ADD CONSTRAINT fk_user_done_quest_user
    FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE user_authorities DROP CONSTRAINT fk_user_auth_user;
ALTER TABLE user_authorities ADD CONSTRAINT fk_user_auth_user
    FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE user_milestones DROP CONSTRAINT fk_user_milestones_user;
ALTER TABLE user_milestones ADD CONSTRAINT fk_user_milestones_user
    FOREIGN KEY (user_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE referrals DROP CONSTRAINT fk_referrals_inviter;
ALTER TABLE referrals ADD CONSTRAINT fk_referrals_inviter
    FOREIGN KEY (inviter_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

ALTER TABLE referrals DROP CONSTRAINT fk_referrals_invitee;
ALTER TABLE referrals ADD CONSTRAINT fk_referrals_invitee
    FOREIGN KEY (invitee_id) REFERENCES user_data(uuid) ON DELETE CASCADE;

-- Keep accounts that were referred by a deleted user, but clear the dangling reference.
ALTER TABLE user_data DROP CONSTRAINT fk_user_referred_by;
ALTER TABLE user_data ADD CONSTRAINT fk_user_referred_by
    FOREIGN KEY (referred_by_id) REFERENCES user_data(uuid) ON DELETE SET NULL;
