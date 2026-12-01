package com.dayquest.common.messaging;

/**
 * Common RabbitMQ constants for messaging between services.
 */
public final class RabbitMQConstants {

    private RabbitMQConstants() {
        // Utility class - no instantiation
    }

    // Exchange names
    public static final String NOTIFICATION_EXCHANGE = "notification.exchange";
    public static final String USER_EXCHANGE = "user.exchange";
    public static final String VIDEO_EXCHANGE = "video.exchange";
    public static final String DLX_EXCHANGE = "dlx.exchange";

    // Dead Letter Queue
    public static final String GLOBAL_DLQ = "global.dlq.v2";

    // Queue names
    public static final String EMAIL_QUEUE = "notification.email.queue.v2";
    public static final String USER_DELETED_VIDEO_QUEUE = "user.deleted.video.queue.v2";
    public static final String USER_DELETED_QUEST_QUEUE = "user.deleted.quest.queue.v2";
    public static final String USER_DELETED_SOCIAL_QUEUE = "user.deleted.social.queue.v2";
    public static final String VIDEO_HASHTAGS_SOCIAL_QUEUE = "video.hashtags.social.queue.v2";

    // Routing keys
    public static final String EMAIL_ROUTING_KEY = "email.send";
    public static final String USER_DELETED_ROUTING_KEY = "user.deleted";
    public static final String VIDEO_HASHTAGS_ROUTING_KEY = "video.hashtags";

    // Quest video stored -> quest-service marks the daily quest done
    public static final String VIDEO_UPLOADED_QUEST_QUEUE = "video.uploaded.quest.queue.v1";
    public static final String VIDEO_UPLOADED_ROUTING_KEY = "video.uploaded";

    // Automatic moderation (bans, report threshold) -> video-service
    public static final String MODERATION_VIDEO_QUEUE = "moderation.video.queue.v1";
    public static final String MODERATION_ROUTING_KEY = "moderation.content";
}

