package com.dayquest.videoservice.service;

import com.dayquest.videoservice.dto.VideoUploadRequest;
import com.dayquest.videoservice.model.Video;
import com.dayquest.videoservice.repository.VideoRatingRepository;
import com.dayquest.videoservice.repository.VideoRepository;
import com.dayquest.videoservice.repository.ViewedVideoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("VideoService group videos")
class VideoServiceGroupTest {

    @Mock private VideoRepository videoRepository;
    @Mock private ViewedVideoRepository viewedVideoRepository;
    @Mock private VideoRatingRepository videoRatingRepository;
    @Mock private StorageService storageService;
    @Mock private GroupMembershipClient membership;
    @Mock private GroupQuestClient groupQuests;

    private VideoService videoService;

    private final UUID groupId = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID todaysQuest = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        videoService = new VideoService(videoRepository, viewedVideoRepository, videoRatingRepository, storageService);
        ReflectionTestUtils.setField(videoService, "groupMembershipClient", membership);
        ReflectionTestUtils.setField(videoService, "groupQuestClient", groupQuests);
    }

    private VideoUploadRequest groupUpload(UUID questUuid) {
        VideoUploadRequest request = new VideoUploadRequest();
        request.setTitle("my take");
        request.setGroupUuid(groupId);
        request.setQuestUuid(questUuid);
        request.setQuestTitle("whatever the client says");
        return request;
    }

    @Test
    @DisplayName("Public uploads are left untouched")
    void publicUploadUntouched() {
        VideoUploadRequest request = new VideoUploadRequest();
        request.setQuestTitle("Public quest");

        videoService.prepareGroupUpload(request, user);

        assertEquals("Public quest", request.getQuestTitle());
        verifyNoInteractions(membership, groupQuests);
    }

    @Test
    @DisplayName("A group upload is pinned to today's group quest, title from quest-service")
    void pinnedToTodaysQuest() {
        when(membership.requireMember(groupId, user)).thenReturn(GroupMembershipClient.Role.MEMBER);
        when(groupQuests.todaysQuest(groupId, user))
                .thenReturn(Optional.of(new GroupQuestClient.TodaysQuest(todaysQuest, "Sing in public")));
        VideoUploadRequest request = groupUpload(null);

        videoService.prepareGroupUpload(request, user);

        assertEquals(todaysQuest, request.getQuestUuid());
        assertEquals("Sing in public", request.getQuestTitle());
    }

    @Test
    @DisplayName("Uploading for another quest than today's is rejected")
    void wrongQuestRejected() {
        when(membership.requireMember(groupId, user)).thenReturn(GroupMembershipClient.Role.MEMBER);
        when(groupQuests.todaysQuest(groupId, user))
                .thenReturn(Optional.of(new GroupQuestClient.TodaysQuest(todaysQuest, "Sing")));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> videoService.prepareGroupUpload(groupUpload(UUID.randomUUID()), user));
        assertEquals(HttpStatus.BAD_REQUEST.value(), e.getStatusCode().value());
    }

    @Test
    @DisplayName("Non-members cannot upload into a group")
    void nonMemberRejected() {
        when(membership.requireMember(groupId, user)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));

        assertThrows(ResponseStatusException.class, () -> videoService.prepareGroupUpload(groupUpload(null), user));
        verifyNoInteractions(groupQuests);
    }

    @Test
    @DisplayName("Group videos are visible to members only, public videos to everyone")
    void visibility() {
        Video publicVideo = Video.builder().uuid(UUID.randomUUID()).build();
        Video groupVideo = Video.builder().uuid(UUID.randomUUID()).groupUuid(groupId).build();
        UUID outsider = UUID.randomUUID();
        when(membership.roleOf(groupId, user)).thenReturn(Optional.of(GroupMembershipClient.Role.MEMBER));
        when(membership.roleOf(groupId, outsider)).thenReturn(Optional.empty());

        assertTrue(videoService.canSee(publicVideo, null));
        assertTrue(videoService.canSee(groupVideo, user));
        assertFalse(videoService.canSee(groupVideo, outsider));
        assertFalse(videoService.canSee(groupVideo, null));
    }
}
