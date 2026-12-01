package com.dayquest.videoservice.model;

public enum VideoStatus {
    PROCESSING,
    ACTIVE,
    DELETED,
    BLOCKED,
    UNDER_REVIEW,
    /** Set by the CDN worker when a transcode can't be done; shown only to the uploader. */
    FAILED
}

