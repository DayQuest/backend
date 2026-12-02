package com.dayquest.videoservice.controller;

import com.dayquest.videoservice.dto.VideoDTO;
import com.dayquest.videoservice.dto.VideoEdit;
import com.dayquest.videoservice.dto.VideoUploadRequest;
import com.dayquest.videoservice.model.Video;
import com.dayquest.videoservice.model.VideoStatus;
import com.dayquest.videoservice.service.VideoService;
import com.dayquest.videoservice.service.VideoFileType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/videos")
@Tag(name = "Videos", description = "Video management endpoints")
public class VideoController {

    private static final Logger logger = LoggerFactory.getLogger(VideoController.class);

    private final VideoService videoService;

    public VideoController(VideoService videoService) {
        this.videoService = videoService;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a new video")
    public CompletableFuture<ResponseEntity<Object>> uploadVideo(
            @RequestParam("file") MultipartFile file,
            @RequestParam("title") String title,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "questUuid", required = false) UUID questUuid,
            @RequestParam(value = "hashtags", required = false) List<String> hashtags,
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestParam(value = "questTitle", required = false) String questTitle,
            @RequestHeader(value = "X-Username", required = false) String username,
            @RequestParam(value = "trimStart", required = false) Double trimStart,
            @RequestParam(value = "trimEnd", required = false) Double trimEnd,
            @RequestParam(value = "segments", required = false) String segments,
            @RequestParam(value = "mute", required = false) Boolean mute,
            @RequestParam(value = "groupUuid", required = false) UUID groupUuid) {

        UUID userUuid = UUID.fromString(userIdHeader);

        ResponseEntity<Object> rejected = validateUpload(file, title, description);
        if (rejected != null) {
            return CompletableFuture.completedFuture(rejected);
        }
        VideoEdit edit;
        try {
            edit = VideoEdit.of(segments, trimStart, trimEnd, mute);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.badRequest().body(Map.of("error", e.getMessage())));
        }

        VideoUploadRequest request = new VideoUploadRequest();
        request.setTitle(title);
        request.setDescription(description);
        request.setQuestUuid(questUuid);
        request.setHashtags(hashtags);
        request.setQuestTitle(questTitle != null && questTitle.length() > MAX_QUEST_TITLE_LENGTH
                ? questTitle.substring(0, MAX_QUEST_TITLE_LENGTH) : questTitle);
        request.setUploaderUsername(username);
        request.setEdit(edit);
        request.setGroupUuid(groupUuid);
        // Group uploads: member check + pin to the group's quest of today (throws 404/400/503).
        videoService.prepareGroupUpload(request, userUuid);

        return videoService.uploadVideo(file, request, userUuid)
                .thenApply(video -> ResponseEntity.ok((Object) videoService.toDTO(video, userUuid)))
                .exceptionally(ex -> {
                    logger.error("Upload failed", ex);
                    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                            .body(Map.of("error", "Upload failed"));
                });
    }

    static final int MAX_TITLE_LENGTH = 100;
    static final int MAX_DESCRIPTION_LENGTH = 1000;
    static final int MAX_QUEST_TITLE_LENGTH = 255;

    /** Cheap checks before anything is stored; null means the upload may proceed. */
    static ResponseEntity<Object> validateUpload(MultipartFile file, String title, String description) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No video file"));
        }
        if (title == null || title.isBlank() || title.trim().length() > MAX_TITLE_LENGTH) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Title must be 1-" + MAX_TITLE_LENGTH + " characters"));
        }
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Description must be at most " + MAX_DESCRIPTION_LENGTH + " characters"));
        }
        try {
            if (VideoFileType.sniff(file.getInputStream()).isEmpty()) {
                return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                        .body(Map.of("error", "Only MP4, MOV or WebM videos are supported"));
            }
        } catch (java.io.IOException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Could not read the uploaded file"));
        }
        return null;
    }

    @GetMapping("/{uuid}")
    @Operation(summary = "Get video by UUID")
    public ResponseEntity<?> getVideo(
            @PathVariable UUID uuid,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {

        UUID userUuid = userIdHeader != null ? UUID.fromString(userIdHeader) : null;

        Optional<Video> videoOpt = videoService.getVideo(uuid);
        if (videoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Video video = videoOpt.get();
        boolean isAdmin = roles.contains("ROLE_ADMIN");
        boolean isOwner = userUuid != null && userUuid.equals(video.getUserUuid());
        if (video.getStatus() != VideoStatus.ACTIVE && !isAdmin && !isOwner) {
            return ResponseEntity.notFound().build();
        }

        if (videoService.isHiddenFor(video.getUserUuid(), userUuid)) {
            return ResponseEntity.notFound().build();
        }

        if (!isAdmin && !isOwner && !videoService.canSee(video, userUuid)) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(videoService.toDTO(video, userUuid));
    }

    @GetMapping("/groups/{groupId}")
    @Operation(summary = "A friend group's videos, newest first (members only)",
            description = "With questUuid, only the videos for that group quest, e.g. today's, "
                    + "which tells the app who in the group has done it.")
    public ResponseEntity<List<VideoDTO>> getGroupVideos(
            @PathVariable UUID groupId,
            @RequestParam(required = false) UUID questUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID viewer = UUID.fromString(userIdHeader);
        List<VideoDTO> dtos = videoService.getGroupVideos(groupId, viewer, questUuid).stream()
                .map(v -> videoService.toDTO(v, viewer))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    /** True when the video exists and the user may see it (group videos: members only). */
    private boolean visibleTo(UUID videoUuid, UUID userUuid) {
        return videoService.getVideo(videoUuid)
                .map(v -> userUuid.equals(v.getUserUuid()) || videoService.canSee(v, userUuid))
                .orElse(false);
    }

    @GetMapping
    @Operation(summary = "Get videos with filters and sorting")
    public ResponseEntity<Page<VideoDTO>> getVideos(
            @RequestParam(required = false) UUID userUuid,
            @RequestParam(required = false) UUID questUuid,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") Sort.Direction sortDirection,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader) {

        UUID currentUserUuid = userIdHeader != null ? UUID.fromString(userIdHeader) : null;

        Sort sort = Sort.by(sortDirection, sortBy);
        Page<Video> videos = videoService.getVideos(
                userUuid, questUuid, currentUserUuid, PageRequest.of(page, size, sort));

        Page<VideoDTO> dtos = videos.map(v -> videoService.toDTO(v, currentUserUuid));

        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/mine")
    @Operation(summary = "Get all videos owned by the authenticated user (all statuses)")
    public ResponseEntity<List<VideoDTO>> getMyVideos(
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID currentUserUuid = UUID.fromString(userIdHeader);
        List<VideoDTO> dtos = videoService.getVideosByOwner(currentUserUuid).stream()
                .map(v -> videoService.toDTO(v, currentUserUuid))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/user/{userUuid}")
    @Operation(summary = "Get a user's public videos (ACTIVE only), newest first")
    public ResponseEntity<List<VideoDTO>> getUserVideos(
            @PathVariable UUID userUuid,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader) {
        UUID viewer = userIdHeader != null && !userIdHeader.isBlank() ? UUID.fromString(userIdHeader) : null;
        List<VideoDTO> dtos = videoService.getPublicVideosByOwner(userUuid).stream()
                .map(v -> videoService.toDTO(v, viewer))
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @GetMapping("/following")
    @Operation(summary = "Get videos from followed creators")
    public ResponseEntity<Page<VideoDTO>> getFollowingVideos(
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") Sort.Direction sortDirection) {

        UUID currentUserUuid = UUID.fromString(userIdHeader);
        Set<String> allowedSortFields = Set.of("createdAt", "score", "views", "upVotes", "title");
        String effectiveSortBy = allowedSortFields.contains(sortBy) ? sortBy : "createdAt";
        int effectivePage = Math.max(page, 0);
        int effectiveSize = Math.min(Math.max(size, 1), 50);

        Sort sort = Sort.by(sortDirection, effectiveSortBy);
        Page<Video> videos = videoService.getFollowingVideos(
                currentUserUuid,
                PageRequest.of(effectivePage, effectiveSize, sort));

        return ResponseEntity.ok(videos.map(v -> videoService.toDTO(v, currentUserUuid)));
    }

    @PostMapping("/next")
    @Operation(summary = "Get next video for user feed")
    public ResponseEntity<?> getNextVideo(@RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);

        Optional<Video> videoOpt = videoService.getNextVideo(userUuid);
        if (videoOpt.isEmpty()) {
            return ResponseEntity.noContent().build();
        }

        return ResponseEntity.ok(videoService.toDTO(videoOpt.get(), userUuid));
    }

    @DeleteMapping("/{uuid}")
    @Operation(
            summary = "Delete a video",
            description = "Soft-deletes a video and removes associated ratings and view records. " +
                    "Cross-service comment cleanup (social-service) is handled asynchronously " +
                    "via RabbitMQ — planned future enhancement."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Video deleted"),
            @ApiResponse(responseCode = "403", description = "Not the video owner")
    })
    public ResponseEntity<?> deleteVideo(
            @PathVariable UUID uuid,
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {

        UUID userUuid = UUID.fromString(userIdHeader);
        boolean isAdmin = roles.contains("ROLE_ADMIN");

        boolean deleted = videoService.deleteVideo(uuid, userUuid, isAdmin);
        if (!deleted) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Cannot delete video"));
        }

        return ResponseEntity.ok(Map.of("message", "Video deleted"));
    }

    @PostMapping("/{uuid}/hide")
    @Operation(summary = "Hide a video (admin)", description = "Moves a video to UNDER_REVIEW so it disappears from all feeds.")
    public ResponseEntity<?> hideVideo(
            @PathVariable UUID uuid,
            @RequestBody(required = false) Map<String, String> body,
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!roles.contains("ROLE_ADMIN")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Admin role required"));
        }

        UUID moderatorUuid = UUID.fromString(userIdHeader);
        String reason = body != null ? body.get("reason") : null;
        return videoService.hideVideo(uuid, moderatorUuid, reason)
                .<ResponseEntity<?>>map(video -> ResponseEntity.ok(Map.of(
                        "message", "Video hidden",
                        "uuid", video.getUuid(),
                        "status", video.getStatus().name())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Video not found or deleted")));
    }

    @PostMapping("/{uuid}/unhide")
    @Operation(summary = "Restore a hidden video (admin)", description = "Moves an UNDER_REVIEW video back to ACTIVE.")
    public ResponseEntity<?> unhideVideo(
            @PathVariable UUID uuid,
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!roles.contains("ROLE_ADMIN")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Admin role required"));
        }

        UUID moderatorUuid = UUID.fromString(userIdHeader);
        return videoService.unhideVideo(uuid, moderatorUuid)
                .<ResponseEntity<?>>map(video -> ResponseEntity.ok(Map.of(
                        "message", "Video restored",
                        "uuid", video.getUuid(),
                        "status", video.getStatus().name())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Video not found or deleted")));
    }

    @PostMapping("/{uuid}/vote")
    @Operation(
            summary = "Vote on a video (upvote/downvote)",
            description = "Casts a vote (upvote or downvote) on a video. Pass `isUpvote=true` to upvote or `isUpvote=false` to downvote. " +
                    "Voting again with the same type removes the existing vote (toggle)."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Vote recorded"),
            @ApiResponse(responseCode = "404", description = "Video not found")
    })
    public ResponseEntity<?> voteVideo(
            @PathVariable UUID uuid,
            @RequestHeader("X-User-Id") String userIdHeader,
            @RequestParam boolean isUpvote) {

        UUID userUuid = UUID.fromString(userIdHeader);
        if (!visibleTo(uuid, userUuid)) {
            return ResponseEntity.notFound().build();
        }
        boolean success = isUpvote
                ? videoService.upvoteVideo(uuid, userUuid)
                : videoService.downvoteVideo(uuid, userUuid);

        if (!success) {
            return ResponseEntity.notFound().build();
        }

        String voteType = isUpvote ? "upvote" : "downvote";
        return ResponseEntity.ok(Map.of("message", "Vote recorded", "voteType", voteType));
    }

    @PostMapping("/{uuid}/view")
    @Operation(summary = "Mark video as viewed")
    public ResponseEntity<?> markAsViewed(
            @PathVariable UUID uuid,
            @RequestHeader("X-User-Id") String userIdHeader) {

        UUID userUuid = UUID.fromString(userIdHeader);
        if (!visibleTo(uuid, userUuid)) {
            return ResponseEntity.notFound().build();
        }
        videoService.markAsViewed(userUuid, uuid);

        return ResponseEntity.ok(Map.of("message", "Marked as viewed"));
    }
}