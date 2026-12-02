package com.dayquest.videoservice.integration;

import com.dayquest.videoservice.model.Video;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.repository.VideoRepository;
import com.dayquest.videoservice.service.GroupMembershipClient;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Group videos must never leave their group. */
@AutoConfigureMockMvc
class GroupVideoIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private VideoRepository videoRepository;

    @MockBean
    private MinioClient minioClient;

    @MockBean
    private GroupMembershipClient groupMembershipClient;

    private final UUID groupId = UUID.randomUUID();
    private final UUID uploader = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();
    private Video groupVideo;
    private Video publicVideo;

    @BeforeEach
    void setUp() {
        groupVideo = save(groupId);
        publicVideo = save(null);

        when(groupMembershipClient.roleOf(any(), any())).thenReturn(Optional.empty());
        when(groupMembershipClient.roleOf(groupId, member)).thenReturn(Optional.of(GroupMembershipClient.Role.MEMBER));
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND))
                .when(groupMembershipClient).requireMember(any(), any());
        doReturn(GroupMembershipClient.Role.MEMBER)
                .when(groupMembershipClient).requireMember(eq(groupId), eq(member));
    }

    private Video save(UUID group) {
        Video video = new Video();
        video.setUserUuid(uploader);
        video.setTitle(group != null ? "group video" : "public video");
        video.setFilePath("http://localhost/minio/" + UUID.randomUUID() + ".mp4");
        video.setStatus(VideoStatus.ACTIVE);
        video.setGroupUuid(group);
        video.setCreatedAt(LocalDateTime.now());
        video.setUpdatedAt(LocalDateTime.now());
        return videoRepository.save(video);
    }

    @Test
    void publicFeedLeavesGroupVideosOut() throws Exception {
        mockMvc.perform(get("/videos").param("size", "200"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].uuid", hasItem(publicVideo.getUuid().toString())))
                .andExpect(jsonPath("$.content[*].uuid", not(hasItem(groupVideo.getUuid().toString()))));
    }

    @Test
    void profileLeavesGroupVideosOut() throws Exception {
        mockMvc.perform(get("/videos/user/" + uploader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].uuid", hasItem(publicVideo.getUuid().toString())))
                .andExpect(jsonPath("$[*].uuid", not(hasItem(groupVideo.getUuid().toString()))));
    }

    @Test
    void outsidersAndGuestsGet404OnAGroupVideo() throws Exception {
        mockMvc.perform(get("/videos/" + groupVideo.getUuid()).header("X-User-Id", outsider.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/videos/" + groupVideo.getUuid()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/videos/" + groupVideo.getUuid() + "/vote")
                        .param("isUpvote", "true")
                        .header("X-User-Id", outsider.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void membersSeeTheGroupVideo() throws Exception {
        mockMvc.perform(get("/videos/" + groupVideo.getUuid()).header("X-User-Id", member.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groupUuid").value(groupId.toString()));
        mockMvc.perform(get("/videos/groups/" + groupId).header("X-User-Id", member.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].uuid", hasItem(groupVideo.getUuid().toString())))
                .andExpect(jsonPath("$[*].uuid", not(hasItem(publicVideo.getUuid().toString()))));
    }

    @Test
    void outsidersCannotReadTheGroupFeed() throws Exception {
        mockMvc.perform(get("/videos/groups/" + groupId).header("X-User-Id", outsider.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void nextVideoNeverServesAGroupVideo() throws Exception {
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/videos/next").header("X-User-Id", UUID.randomUUID().toString()))
                    .andExpect(jsonPath("$.groupUuid").doesNotExist());
        }
    }
}
