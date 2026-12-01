package com.dayquest.videoservice.controller;

import com.dayquest.videoservice.dto.VideoDTO;
import com.dayquest.videoservice.dto.VideoUploadRequest;
import com.dayquest.videoservice.model.Video;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.service.VideoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("VideoController Unit Tests")
class VideoControllerTest {

    /** "....ftypisom" — the start of an ordinary phone MP4. */
    static final byte[] MP4_HEADER = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0};

    @Test
    @DisplayName("Rejects a non-video file disguised as clip.mp4 with 415, before anything is stored")
    void rejectsDisguisedFile() {
        MockMultipartFile fake = new MockMultipartFile("file", "clip.mp4", "video/mp4",
                "<html><script>alert(1)</script></html>".getBytes());

        ResponseEntity<Object> response = videoController.uploadVideo(
                fake, "Title", null, null, null, UUID.randomUUID().toString(), null, null).join();

        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, response.getStatusCode());
        org.mockito.Mockito.verifyNoInteractions(videoService);
    }

    @Test
    @DisplayName("Rejects blank and overlong titles and overlong descriptions with 400")
    void rejectsBadText() {
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", MP4_HEADER);

        assertEquals(HttpStatus.BAD_REQUEST, VideoController.validateUpload(file, " ", null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, VideoController.validateUpload(file, "x".repeat(101), null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, VideoController.validateUpload(file, "ok", "x".repeat(1001)).getStatusCode());
        assertEquals(null, VideoController.validateUpload(file, "ok", "fine"));
    }

    @Mock
    private VideoService videoService;

    @InjectMocks
    private VideoController videoController;

    @Test
    @DisplayName("Should return following videos feed for authenticated user")
    void shouldReturnFollowingFeed() {
        UUID userId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        Video video = Video.builder().uuid(videoId).userUuid(UUID.randomUUID()).status(VideoStatus.ACTIVE).build();
        VideoDTO dto = VideoDTO.builder().uuid(videoId).title("Followed Video").build();

        when(videoService.getFollowingVideos(eq(userId), any())).thenReturn(new PageImpl<>(List.of(video)));
        when(videoService.toDTO(video, userId)).thenReturn(dto);

        ResponseEntity<Page<VideoDTO>> response = videoController.getFollowingVideos(
                userId.toString(), 0, 20, "createdAt", Sort.Direction.DESC);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().getTotalElements());
        assertEquals("Followed Video", response.getBody().getContent().get(0).getTitle());
    }

    @Test
    @DisplayName("Should pass optional hashtags to VideoService.uploadVideo")
    void shouldForwardHashtagsOnUpload() {
        UUID userId = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", MP4_HEADER);
        Video saved = Video.builder().uuid(videoId).hashtags(List.of("quest", "daily")).build();
        VideoDTO dto = VideoDTO.builder().uuid(videoId).hashtags(List.of("quest", "daily")).build();

        when(videoService.uploadVideo(eq(file), any(VideoUploadRequest.class), eq(userId)))
                .thenReturn(CompletableFuture.completedFuture(saved));
        when(videoService.toDTO(saved, userId)).thenReturn(dto);

        ResponseEntity<Object> response = videoController.uploadVideo(
                file, "Title", "Desc", null, List.of("#quest", "daily"), userId.toString(), null, null).join();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        ArgumentCaptor<VideoUploadRequest> reqCaptor = ArgumentCaptor.forClass(VideoUploadRequest.class);
        verify(videoService).uploadVideo(eq(file), reqCaptor.capture(), eq(userId));
        assertEquals(List.of("#quest", "daily"), reqCaptor.getValue().getHashtags());
    }

    @Test
    @DisplayName("Stores the gateway's X-Username and the quest title so the feed can show them")
    void shouldForwardUsernameAndQuestTitle() {
        UUID userId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "clip.mp4", "video/mp4", MP4_HEADER);
        Video saved = Video.builder().uuid(UUID.randomUUID()).build();

        when(videoService.uploadVideo(eq(file), any(VideoUploadRequest.class), eq(userId)))
                .thenReturn(CompletableFuture.completedFuture(saved));
        when(videoService.toDTO(saved, userId)).thenReturn(VideoDTO.builder().build());

        videoController.uploadVideo(file, "Title", "Desc", UUID.randomUUID(), null, userId.toString(),
                "Buy just one grape", "luca").join();

        ArgumentCaptor<VideoUploadRequest> reqCaptor = ArgumentCaptor.forClass(VideoUploadRequest.class);
        verify(videoService).uploadVideo(eq(file), reqCaptor.capture(), eq(userId));
        assertEquals("luca", reqCaptor.getValue().getUploaderUsername());
        assertEquals("Buy just one grape", reqCaptor.getValue().getQuestTitle());
    }

    @Test
    @DisplayName("GET /videos/user/{uuid} returns that user's active videos, guests included")
    void userVideosForGuest() {
        UUID owner = UUID.randomUUID();
        Video active = Video.builder().uuid(UUID.randomUUID()).build();
        VideoDTO dto = VideoDTO.builder().uuid(active.getUuid()).build();
        when(videoService.getPublicVideosByOwner(owner)).thenReturn(List.of(active));
        when(videoService.toDTO(active, null)).thenReturn(dto);

        ResponseEntity<List<VideoDTO>> response = videoController.getUserVideos(owner, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(List.of(dto), response.getBody());
    }
}
