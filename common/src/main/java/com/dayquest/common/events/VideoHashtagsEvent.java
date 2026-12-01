package com.dayquest.common.events;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Event fired when a video with hashtags is uploaded so social-service can index them asynchronously.
 */
public class VideoHashtagsEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    private UUID videoUuid;
    private List<String> hashtags;
    private LocalDateTime timestamp;

    public VideoHashtagsEvent() {
    }

    public VideoHashtagsEvent(UUID videoUuid, List<String> hashtags, LocalDateTime timestamp) {
        this.videoUuid = videoUuid;
        this.hashtags = hashtags;
        this.timestamp = timestamp;
    }

    public UUID getVideoUuid() {
        return videoUuid;
    }

    public void setVideoUuid(UUID videoUuid) {
        this.videoUuid = videoUuid;
    }

    public List<String> getHashtags() {
        return hashtags;
    }

    public void setHashtags(List<String> hashtags) {
        this.hashtags = hashtags;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
