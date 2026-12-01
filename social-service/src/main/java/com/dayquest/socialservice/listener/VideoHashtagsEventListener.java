package com.dayquest.socialservice.listener;

import com.dayquest.common.events.VideoHashtagsEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.socialservice.service.HashtagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class VideoHashtagsEventListener {

    private static final Logger logger = LoggerFactory.getLogger(VideoHashtagsEventListener.class);

    private final HashtagService hashtagService;

    public VideoHashtagsEventListener(HashtagService hashtagService) {
        this.hashtagService = hashtagService;
    }

    @RabbitListener(queues = RabbitMQConstants.VIDEO_HASHTAGS_SOCIAL_QUEUE)
    @Transactional
    public void handleVideoHashtagsEvent(VideoHashtagsEvent event) {
        if (event == null || event.getHashtags() == null || event.getHashtags().isEmpty()) {
            return;
        }
        try {
            hashtagService.processHashtags(event.getHashtags());
            logger.debug("Processed {} hashtags for video {}", event.getHashtags().size(), event.getVideoUuid());
        } catch (Exception e) {
            logger.error("Failed to process hashtags for video {}: {}", event.getVideoUuid(), e.getMessage(), e);
            throw e;
        }
    }
}
