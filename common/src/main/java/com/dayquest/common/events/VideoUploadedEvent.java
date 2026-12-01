package com.dayquest.common.events;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Fired by video-service once a quest video is stored, so quest-service can mark the
 * uploader's daily quest as done without the client having to report it.
 */
public class VideoUploadedEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    private UUID videoUuid;
    private UUID userUuid;
    private UUID questUuid;
    private LocalDateTime timestamp;

    public VideoUploadedEvent() {
    }

    public VideoUploadedEvent(UUID videoUuid, UUID userUuid, UUID questUuid, LocalDateTime timestamp) {
        this.videoUuid = videoUuid;
        this.userUuid = userUuid;
        this.questUuid = questUuid;
        this.timestamp = timestamp;
    }

    public UUID getVideoUuid() { return videoUuid; }
    public void setVideoUuid(UUID videoUuid) { this.videoUuid = videoUuid; }
    public UUID getUserUuid() { return userUuid; }
    public void setUserUuid(UUID userUuid) { this.userUuid = userUuid; }
    public UUID getQuestUuid() { return questUuid; }
    public void setQuestUuid(UUID questUuid) { this.questUuid = questUuid; }
    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
}
