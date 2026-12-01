package com.dayquest.videoservice.listener;

import com.dayquest.common.events.ContentModerationEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.repository.VideoRepository;
import com.dayquest.videoservice.service.VideoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies automatic moderation decisions made in other services.
 * A ban parks the user's live videos as BLOCKED (a status nothing else uses),
 * so an unban restores exactly those and never videos a moderator hid on their own.
 */
@Component
public class ContentModerationListener {

    private static final Logger logger = LoggerFactory.getLogger(ContentModerationListener.class);

    private final VideoRepository videoRepository;
    private final VideoService videoService;

    public ContentModerationListener(VideoRepository videoRepository, VideoService videoService) {
        this.videoRepository = videoRepository;
        this.videoService = videoService;
    }

    @RabbitListener(queues = RabbitMQConstants.MODERATION_VIDEO_QUEUE)
    @Transactional
    public void handle(ContentModerationEvent event) {
        if (event == null || event.getAction() == null) {
            return;
        }
        switch (event.getAction()) {
            case HIDE_USER_CONTENT -> {
                int hidden = videoRepository.moveUserVideos(event.getUserId(), VideoStatus.ACTIVE, VideoStatus.BLOCKED);
                logger.info("Banned user {}: {} videos blocked", event.getUserId(), hidden);
            }
            case RESTORE_USER_CONTENT -> {
                int restored = videoRepository.moveUserVideos(event.getUserId(), VideoStatus.BLOCKED, VideoStatus.ACTIVE);
                logger.info("Unbanned user {}: {} videos restored", event.getUserId(), restored);
            }
            case HIDE_VIDEO -> videoService.hideVideo(event.getVideoId(), null, event.getReason())
                    .ifPresent(v -> logger.info("Video {} auto-hidden pending review: {}", v.getUuid(), event.getReason()));
        }
    }
}
