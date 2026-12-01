package com.dayquest.questservice.listener;

import com.dayquest.common.events.VideoUploadedEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.questservice.services.QuestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Marks the uploader's daily quest done when video-service stores a video for it.
 */
@Component
public class VideoUploadedEventListener {

    private static final Logger logger = LoggerFactory.getLogger(VideoUploadedEventListener.class);

    private final QuestService questService;

    public VideoUploadedEventListener(QuestService questService) {
        this.questService = questService;
    }

    @RabbitListener(queues = RabbitMQConstants.VIDEO_UPLOADED_QUEST_QUEUE)
    public void handleVideoUploaded(VideoUploadedEvent event) {
        if (event == null || event.getUserUuid() == null || event.getQuestUuid() == null) {
            return;
        }
        boolean completed = questService.completeDailyQuestForVideo(event.getUserUuid(), event.getQuestUuid());
        logger.debug("Video {} uploaded for quest {}: daily quest completed={}",
                event.getVideoUuid(), event.getQuestUuid(), completed);
    }
}
