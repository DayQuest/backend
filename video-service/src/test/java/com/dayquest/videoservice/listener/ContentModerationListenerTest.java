package com.dayquest.videoservice.listener;

import com.dayquest.common.events.ContentModerationEvent;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.repository.VideoRepository;
import com.dayquest.videoservice.service.VideoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ContentModerationListener")
class ContentModerationListenerTest {

    @Mock
    private VideoRepository videoRepository;

    @Mock
    private VideoService videoService;

    @InjectMocks
    private ContentModerationListener listener;

    @Test
    void banBlocksOnlyLiveVideos() {
        UUID user = UUID.randomUUID();
        listener.handle(ContentModerationEvent.hideUserContent(user, "spam"));
        verify(videoRepository).moveUserVideos(user, VideoStatus.ACTIVE, VideoStatus.BLOCKED);
    }

    @Test
    void unbanRestoresOnlyBanBlockedVideos() {
        UUID user = UUID.randomUUID();
        listener.handle(ContentModerationEvent.restoreUserContent(user));
        verify(videoRepository).moveUserVideos(user, VideoStatus.BLOCKED, VideoStatus.ACTIVE);
    }

    @Test
    void reportThresholdHidesTheVideoForReview() {
        UUID video = UUID.randomUUID();
        when(videoService.hideVideo(video, null, "Auto-hidden")).thenReturn(Optional.empty());
        listener.handle(ContentModerationEvent.hideVideo(video, "Auto-hidden"));
        verify(videoService).hideVideo(video, null, "Auto-hidden");
        verifyNoInteractions(videoRepository);
    }
}
