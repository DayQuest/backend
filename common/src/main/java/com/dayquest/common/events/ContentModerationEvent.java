package com.dayquest.common.events;

import java.io.Serializable;
import java.util.UUID;

/**
 * Automatic content moderation, consumed by video-service.
 * <ul>
 *   <li>HIDE_USER_CONTENT / RESTORE_USER_CONTENT: a user was banned / unbanned (user-service).</li>
 *   <li>HIDE_VIDEO: a video crossed the distinct-reporter threshold (content-service);
 *       it goes to UNDER_REVIEW until a moderator decides.</li>
 * </ul>
 */
public class ContentModerationEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    public enum Action { HIDE_USER_CONTENT, RESTORE_USER_CONTENT, HIDE_VIDEO }

    private Action action;
    private UUID userId;
    private UUID videoId;
    private String reason;

    public ContentModerationEvent() {
    }

    public ContentModerationEvent(Action action, UUID userId, UUID videoId, String reason) {
        this.action = action;
        this.userId = userId;
        this.videoId = videoId;
        this.reason = reason;
    }

    public static ContentModerationEvent hideUserContent(UUID userId, String reason) {
        return new ContentModerationEvent(Action.HIDE_USER_CONTENT, userId, null, reason);
    }

    public static ContentModerationEvent restoreUserContent(UUID userId) {
        return new ContentModerationEvent(Action.RESTORE_USER_CONTENT, userId, null, null);
    }

    public static ContentModerationEvent hideVideo(UUID videoId, String reason) {
        return new ContentModerationEvent(Action.HIDE_VIDEO, null, videoId, reason);
    }

    public Action getAction() { return action; }
    public void setAction(Action action) { this.action = action; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getVideoId() { return videoId; }
    public void setVideoId(UUID videoId) { this.videoId = videoId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
