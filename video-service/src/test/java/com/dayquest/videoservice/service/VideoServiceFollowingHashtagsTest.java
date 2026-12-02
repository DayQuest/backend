package com.dayquest.videoservice.service;

import com.dayquest.common.events.VideoHashtagsEvent;
import com.dayquest.common.events.VideoUploadedEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.videoservice.dto.VideoDTO;
import com.dayquest.videoservice.dto.VideoUploadRequest;
import com.dayquest.videoservice.model.Video;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.repository.VideoRatingRepository;
import com.dayquest.videoservice.repository.VideoRepository;
import com.dayquest.videoservice.repository.ViewedVideoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("VideoService Following & Hashtags Tests")
class VideoServiceFollowingHashtagsTest {

    @Mock private VideoRepository videoRepository;
    @Mock private ViewedVideoRepository viewedVideoRepository;
    @Mock private VideoRatingRepository videoRatingRepository;
    @Mock private StorageService storageService;
    @Mock private UserFollowingClient userFollowingClient;
    @Mock private RabbitTemplate rabbitTemplate;

    private VideoService videoService;

    @BeforeEach
    void setUp() {
        videoService = new VideoService(
                videoRepository,
                viewedVideoRepository,
                videoRatingRepository,
                storageService,
                userFollowingClient,
                rabbitTemplate);
    }

    @Test
    @DisplayName("Should return empty page when user follows nobody")
    void shouldReturnEmptyPageWhenFollowingIsEmpty() {
        UUID userId = UUID.randomUUID();
        when(userFollowingClient.getFollowedUserIds(userId)).thenReturn(List.of());

        Page<Video> page = videoService.getFollowingVideos(userId, PageRequest.of(0, 20));

        assertTrue(page.isEmpty());
        verifyNoInteractions(videoRepository);
    }

    @Test
    @DisplayName("Should return active videos for followed creators")
    void shouldReturnFollowingVideos() {
        UUID userId = UUID.randomUUID();
        UUID followed = UUID.randomUUID();
        Video video = Video.builder().uuid(UUID.randomUUID()).userUuid(followed).status(VideoStatus.ACTIVE).build();

        when(userFollowingClient.getFollowedUserIds(userId)).thenReturn(List.of(followed));
        when(videoRepository.findByUserUuidInAndStatusAndGroupUuidIsNullAndDeletedFalse(
                eq(List.of(followed)), eq(VideoStatus.ACTIVE), any()))
                .thenReturn(new PageImpl<>(List.of(video)));

        Page<Video> page = videoService.getFollowingVideos(userId, PageRequest.of(0, 20));

        assertEquals(1, page.getTotalElements());
        assertEquals(video.getUuid(), page.getContent().get(0).getUuid());
    }

    @Test
    @DisplayName("Should normalize hashtags on upload, include in DTO, and survive RabbitMQ failure")
    void shouldNormalizeHashtagsAndHandleRabbitFailureGracefully() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", new byte[]{1, 2, 3});
        VideoUploadRequest req = VideoUploadRequest.builder()
                .title("My Quest")
                .hashtags(List.of("#DayQuest", " fitness!", "dayquest", "###"))
                .uploaderUsername("luca")
                .questTitle("Buy just one grape")
                .build();

        when(videoRepository.save(any(Video.class))).thenAnswer(inv -> {
            Video v = inv.getArgument(0);
            if (v.getUuid() == null) {
                v.setUuid(videoId);
            }
            return v;
        });
        when(storageService.uploadVideo(any(), eq(videoId), any())).thenReturn("videos/clip.mp4");
        doThrow(new RuntimeException("RabbitMQ down"))
                .when(rabbitTemplate).convertAndSend(
                        eq(RabbitMQConstants.VIDEO_EXCHANGE),
                        eq(RabbitMQConstants.VIDEO_HASHTAGS_ROUTING_KEY),
                        any(VideoHashtagsEvent.class));

        Video saved = videoService.uploadVideo(file, req, userId).join();

        assertEquals(VideoStatus.PROCESSING, saved.getStatus());
        assertEquals("videos/clip.mp4", saved.getFilePath());
        assertEquals(List.of("dayquest", "fitness"), saved.getHashtags());

        when(videoRatingRepository.findByUserUuidAndVideoUuid(userId, videoId)).thenReturn(Optional.empty());
        VideoDTO dto = videoService.toDTO(saved, userId);
        assertEquals(List.of("dayquest", "fitness"), dto.getHashtags());
        assertEquals("luca", dto.getUsername());
        assertEquals("Buy just one grape", dto.getQuestTitle());
    }

    @Test
    @DisplayName("A quest upload publishes VideoUploadedEvent so quest-service can mark the quest done")
    void questUploadPublishesUploadedEvent() {
        UUID userId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        UUID questId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", new byte[]{1, 2, 3});
        VideoUploadRequest req = VideoUploadRequest.builder().title("Quest clip").questUuid(questId).build();
        when(videoRepository.save(any(Video.class))).thenAnswer(inv -> {
            Video v = inv.getArgument(0);
            if (v.getUuid() == null) {
                v.setUuid(videoId);
            }
            return v;
        });
        when(storageService.uploadVideo(any(), eq(videoId), any())).thenReturn("clip.mp4");

        videoService.uploadVideo(file, req, userId).join();

        org.mockito.ArgumentCaptor<VideoUploadedEvent> captor = org.mockito.ArgumentCaptor.forClass(VideoUploadedEvent.class);
        verify(rabbitTemplate).convertAndSend(eq(RabbitMQConstants.VIDEO_EXCHANGE),
                eq(RabbitMQConstants.VIDEO_UPLOADED_ROUTING_KEY), captor.capture());
        assertEquals(userId, captor.getValue().getUserUuid());
        assertEquals(questId, captor.getValue().getQuestUuid());
        assertEquals(videoId, captor.getValue().getVideoUuid());
    }
}
