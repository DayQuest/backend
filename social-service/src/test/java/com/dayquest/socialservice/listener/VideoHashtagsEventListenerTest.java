package com.dayquest.socialservice.listener;

import com.dayquest.common.events.VideoHashtagsEvent;
import com.dayquest.socialservice.service.HashtagService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("VideoHashtagsEventListener Unit Tests")
class VideoHashtagsEventListenerTest {

    @Mock
    private HashtagService hashtagService;

    @InjectMocks
    private VideoHashtagsEventListener listener;

    @Test
    @DisplayName("Should forward non-empty hashtags to HashtagService")
    void shouldForwardHashtags() {
        VideoHashtagsEvent event = new VideoHashtagsEvent(
                UUID.randomUUID(), List.of("dayquest", "fitness"), LocalDateTime.now());

        listener.handleVideoHashtagsEvent(event);

        verify(hashtagService).processHashtags(List.of("dayquest", "fitness"));
    }

    @Test
    @DisplayName("Should ignore null or empty hashtag events")
    void shouldIgnoreEmptyEvents() {
        listener.handleVideoHashtagsEvent(new VideoHashtagsEvent(UUID.randomUUID(), List.of(), LocalDateTime.now()));
        listener.handleVideoHashtagsEvent(null);

        verifyNoInteractions(hashtagService);
    }
}
