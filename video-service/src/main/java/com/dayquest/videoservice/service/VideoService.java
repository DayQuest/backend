package com.dayquest.videoservice.service;

import com.dayquest.common.events.VideoHashtagsEvent;
import com.dayquest.common.events.VideoUploadedEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.videoservice.dto.VideoDTO;
import com.dayquest.videoservice.dto.VideoUploadRequest;
import com.dayquest.videoservice.model.*;
import com.dayquest.videoservice.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

@Service
public class VideoService {

    private static final Logger logger = LoggerFactory.getLogger(VideoService.class);
    private static final int MAX_HASHTAGS = 20;
    private static final int MAX_HASHTAG_LENGTH = 64;

    private final VideoRepository videoRepository;
    private final ViewedVideoRepository viewedVideoRepository;
    private final VideoRatingRepository videoRatingRepository;
    private final StorageService storageService;
    private final UserFollowingClient userFollowingClient;
    private final RabbitTemplate rabbitTemplate;

    @Autowired(required = false)
    private UserBlockClient userBlockClient;

    @Autowired(required = false)
    private GroupMembershipClient groupMembershipClient;

    @Autowired(required = false)
    private GroupQuestClient groupQuestClient;

    private static final int MAX_GROUP_FEED = 100;

    public VideoService(
            VideoRepository videoRepository,
            ViewedVideoRepository viewedVideoRepository,
            VideoRatingRepository videoRatingRepository,
            StorageService storageService) {
        this(videoRepository, viewedVideoRepository, videoRatingRepository, storageService, null, null);
    }

    @Autowired
    public VideoService(
            VideoRepository videoRepository,
            ViewedVideoRepository viewedVideoRepository,
            VideoRatingRepository videoRatingRepository,
            StorageService storageService,
            UserFollowingClient userFollowingClient,
            RabbitTemplate rabbitTemplate) {
        this.videoRepository = videoRepository;
        this.viewedVideoRepository = viewedVideoRepository;
        this.videoRatingRepository = videoRatingRepository;
        this.storageService = storageService;
        this.userFollowingClient = userFollowingClient;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Async
    @Transactional
    public CompletableFuture<Video> uploadVideo(MultipartFile file, VideoUploadRequest request, UUID userUuid) {
        return CompletableFuture.supplyAsync(() -> {
            Video video = new Video();
            video.setTitle(request.getTitle());
            video.setDescription(request.getDescription());
            video.setUserUuid(userUuid);
            video.setQuestUuid(request.getQuestUuid());
            video.setQuestTitle(request.getQuestTitle());
            video.setGroupUuid(request.getGroupUuid());
            video.setUploaderUsername(request.getUploaderUsername());
            List<String> normalizedHashtags = normalizeHashtags(request.getHashtags());
            video.setHashtags(normalizedHashtags);
            video.setStatus(VideoStatus.PROCESSING);
            // Set temporary file path to satisfy database constraint before we have the real ID/path
            video.setFilePath("pending_upload");

            video = videoRepository.save(video);

            boolean uploaded = false;
            try {
                String filePath = storageService.uploadVideo(file, video.getUuid(), request.getEdit());
                video.setFilePath(filePath);
                // The CDN worker transcodes the raw upload and flips the status
                // to ACTIVE once the browser-safe video + thumbnail are ready.
                video.setStatus(VideoStatus.PROCESSING);
                video.setThumbnailPath(video.getUuid() + ".jpg");
                uploaded = true;
                logger.info("Video uploaded for processing: {}", video.getUuid());
            } catch (Exception e) {
                video.setStatus(VideoStatus.DELETED);
                logger.error("Failed to upload video: {}", video.getUuid(), e);
            }

            Video savedVideo = videoRepository.save(video);
            // Group videos keep their hashtags but don't feed the public trending list.
            if (uploaded && !normalizedHashtags.isEmpty() && savedVideo.getGroupUuid() == null
                    && rabbitTemplate != null) {
                try {
                    rabbitTemplate.convertAndSend(
                            RabbitMQConstants.VIDEO_EXCHANGE,
                            RabbitMQConstants.VIDEO_HASHTAGS_ROUTING_KEY,
                            new VideoHashtagsEvent(savedVideo.getUuid(), normalizedHashtags, LocalDateTime.now()));
                } catch (Exception e) {
                    logger.warn("Failed to publish hashtags event for video {}: {}", savedVideo.getUuid(), e.getMessage());
                }
            }
            if (uploaded && savedVideo.getQuestUuid() != null && rabbitTemplate != null) {
                try {
                    rabbitTemplate.convertAndSend(
                            RabbitMQConstants.VIDEO_EXCHANGE,
                            RabbitMQConstants.VIDEO_UPLOADED_ROUTING_KEY,
                            new VideoUploadedEvent(savedVideo.getUuid(), userUuid,
                                    savedVideo.getQuestUuid(), LocalDateTime.now()));
                } catch (Exception e) {
                    logger.warn("Failed to publish upload event for video {}: {}", savedVideo.getUuid(), e.getMessage());
                }
            }
            return savedVideo;
        });
    }

    public Optional<Video> getVideo(UUID videoUuid) {
        return videoRepository.findById(videoUuid);
    }

    public Page<Video> getVideos(UUID userUuid, UUID questUuid, Pageable pageable) {
        return getVideos(userUuid, questUuid, null, pageable);
    }

    public Page<Video> getVideos(UUID userUuid, UUID questUuid, UUID currentUserUuid, Pageable pageable) {
        Set<UUID> hiddenUserIds = hiddenUserIdsFor(currentUserUuid);
        Specification<Video> spec = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Default filter: status ACTIVE and deleted false
            predicates.add(criteriaBuilder.equal(root.get("status"), VideoStatus.ACTIVE));
            predicates.add(criteriaBuilder.isFalse(root.get("deleted")));
            predicates.add(criteriaBuilder.isNull(root.get("groupUuid")));

            if (userUuid != null) {
                predicates.add(criteriaBuilder.equal(root.get("userUuid"), userUuid));
            }
            if (questUuid != null) {
                predicates.add(criteriaBuilder.equal(root.get("questUuid"), questUuid));
            }
            if (!hiddenUserIds.isEmpty()) {
                predicates.add(criteriaBuilder.not(root.get("userUuid").in(hiddenUserIds)));
            }

            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };

        return videoRepository.findAll(spec, pageable);
    }

    /**
     * Block filtering (either direction) for a signed-in viewer. Guests and
     * unresolved viewers see the unfiltered feed.
     */
    public Set<UUID> hiddenUserIdsFor(UUID currentUserUuid) {
        if (currentUserUuid == null || userBlockClient == null) {
            return Set.of();
        }
        return userBlockClient.getHiddenUserIds(currentUserUuid);
    }

    public boolean isHiddenFor(UUID ownerUuid, UUID currentUserUuid) {
        return ownerUuid != null && hiddenUserIdsFor(currentUserUuid).contains(ownerUuid);
    }

    /** Public videos are visible to anyone; group videos only to members of that group. */
    public boolean canSee(Video video, UUID viewerUuid) {
        if (video.getGroupUuid() == null) {
            return true;
        }
        if (viewerUuid == null || groupMembershipClient == null) {
            return false;
        }
        return groupMembershipClient.roleOf(video.getGroupUuid(), viewerUuid).isPresent();
    }

    /**
     * For an upload into a friend group: the uploader must be a member and the
     * video is filed under the group's quest of today (title taken from
     * quest-service, not from the client). No-op for public uploads.
     */
    public void prepareGroupUpload(VideoUploadRequest request, UUID userUuid) {
        UUID groupId = request.getGroupUuid();
        if (groupId == null) {
            return;
        }
        if (groupMembershipClient == null || groupQuestClient == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Groups are unavailable");
        }
        groupMembershipClient.requireMember(groupId, userUuid);
        GroupQuestClient.TodaysQuest today = groupQuestClient.todaysQuest(groupId, userUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "The group has no quest today"));
        if (request.getQuestUuid() != null && !request.getQuestUuid().equals(today.questUuid())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not the group's quest today");
        }
        request.setQuestUuid(today.questUuid());
        request.setQuestTitle(today.title());
    }

    /**
     * A friend group's videos, newest first, members only (404 otherwise).
     * With {@code questUuid}, only the videos for that group quest.
     */
    public List<Video> getGroupVideos(UUID groupId, UUID viewerUuid, UUID questUuid) {
        if (groupMembershipClient == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Groups are unavailable");
        }
        groupMembershipClient.requireMember(groupId, viewerUuid);
        Pageable limit = PageRequest.of(0, MAX_GROUP_FEED);
        List<Video> videos = questUuid != null
                ? videoRepository.findByGroupUuidAndQuestUuidAndStatusAndDeletedFalseOrderByCreatedAtDesc(
                        groupId, questUuid, VideoStatus.ACTIVE, limit)
                : videoRepository.findByGroupUuidAndStatusAndDeletedFalseOrderByCreatedAtDesc(
                        groupId, VideoStatus.ACTIVE, limit);
        Set<UUID> hidden = hiddenUserIdsFor(viewerUuid);
        return hidden.isEmpty() ? videos : videos.stream().filter(v -> !hidden.contains(v.getUserUuid())).toList();
    }

    public Page<Video> getVideos(Pageable pageable) {
        return videoRepository.findByStatus(VideoStatus.ACTIVE, pageable);
    }

    public Page<Video> getVideosByUser(UUID userUuid, Pageable pageable) {
        return videoRepository.findByUserUuid(userUuid, pageable);
    }

    public List<Video> getVideosByOwner(UUID userUuid) {
        return videoRepository.findByUserUuidOrderByCreatedAtDesc(userUuid);
    }

    /** What anyone may see on a profile: only finished, non-deleted videos. */
    public List<Video> getPublicVideosByOwner(UUID userUuid) {
        return videoRepository.findByUserUuidAndStatusAndGroupUuidIsNullAndDeletedFalse(userUuid, VideoStatus.ACTIVE)
                .stream()
                .sorted(java.util.Comparator.comparing(Video::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .toList();
    }

    public Page<Video> getVideosByQuest(UUID questUuid, Pageable pageable) {
        return videoRepository.findByQuestUuid(questUuid, pageable);
    }

    public Page<Video> getTrendingVideos(Pageable pageable) {
        return videoRepository.findTrendingVideos(pageable);
    }

    public Page<Video> getLatestVideos(Pageable pageable) {
        return videoRepository.findLatestVideos(pageable);
    }

    public Page<Video> getFollowingVideos(UUID userUuid, Pageable pageable) {
        if (userFollowingClient == null || userUuid == null) {
            return Page.empty(pageable);
        }
        List<UUID> followedIds = new ArrayList<>(userFollowingClient.getFollowedUserIds(userUuid));
        if (followedIds.isEmpty()) {
            return Page.empty(pageable);
        }
        followedIds.removeAll(hiddenUserIdsFor(userUuid));
        if (followedIds.isEmpty()) {
            return Page.empty(pageable);
        }
        return videoRepository.findByUserUuidInAndStatusAndGroupUuidIsNullAndDeletedFalse(
                followedIds, VideoStatus.ACTIVE, pageable);
    }

    public List<String> normalizeHashtags(List<String> rawHashtags) {
        if (rawHashtags == null || rawHashtags.isEmpty()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawHashtags) {
            if (raw == null) {
                continue;
            }
            String cleaned = raw.trim().toLowerCase(Locale.ROOT);
            while (cleaned.startsWith("#")) {
                cleaned = cleaned.substring(1);
            }
            cleaned = cleaned.replaceAll("[^a-z0-9_]", "");
            if (cleaned.isEmpty()) {
                continue;
            }
            if (cleaned.length() > MAX_HASHTAG_LENGTH) {
                cleaned = cleaned.substring(0, MAX_HASHTAG_LENGTH);
            }
            normalized.add(cleaned);
            if (normalized.size() >= MAX_HASHTAGS) {
                break;
            }
        }
        return new ArrayList<>(normalized);
    }

    @Transactional
    public Optional<Video> getNextVideo(UUID userUuid) {
        List<Video> unviewedVideos = videoRepository.findUnviewedVideosByUserUuid(
                userUuid, PageRequest.of(0, 1));

        if (unviewedVideos.isEmpty()) {
            Optional<Video> randomVideo = videoRepository.findRandomVideo();
            randomVideo.ifPresent(video -> markAsViewed(userUuid, video.getUuid()));
            return randomVideo;
        }

        Video video = unviewedVideos.get(0);
        markAsViewed(userUuid, video.getUuid());
        incrementViews(video);
        return Optional.of(video);
    }

    @Transactional
    public void markAsViewed(UUID userUuid, UUID videoUuid) {
        if (!viewedVideoRepository.existsByUserUuidAndVideoUuid(userUuid, videoUuid)) {
            viewedVideoRepository.save(new ViewedVideo(userUuid, videoUuid));
        }
    }

    /**
     * Atomically increments the view counter using a single UPDATE query,
     * avoiding a read-modify-write race condition.
     */
    @Transactional
    public void incrementViews(Video video) {
        videoRepository.incrementViews(video.getUuid());
    }

    /**
     * Soft-deletes a video and cascades deletion of all local ratings and view records.
     * Cross-service cleanup (comments in social-service) should be triggered via a
     * RabbitMQ {@code video.deleted} event consumed by social-service — planned future enhancement.
     */
    @Transactional
    public boolean deleteVideo(UUID videoUuid, UUID userUuid) {
        return deleteVideo(videoUuid, userUuid, false);
    }

    @Transactional
    public boolean deleteVideo(UUID videoUuid, UUID userUuid, boolean adminOverride) {
        Optional<Video> videoOpt = videoRepository.findById(videoUuid);
        if (videoOpt.isEmpty()) {
            return false;
        }

        Video video = videoOpt.get();
        if (!adminOverride && !video.getUserUuid().equals(userUuid)) {
            return false;
        }

        storageService.deleteVideo(video.getFilePath());
        if (video.getThumbnailPath() != null) {
            storageService.deleteThumbnail(video.getThumbnailPath());
        }

        video.setStatus(VideoStatus.DELETED);
        video.setDeleted(true);
        video.setDeletedAt(LocalDateTime.now());
        video.setModeratedByUuid(adminOverride ? userUuid : null);
        video.setModeratedAt(adminOverride ? LocalDateTime.now() : null);
        videoRepository.save(video);

        // Cascade: remove all ratings and view records for this video
        videoRatingRepository.deleteByVideoUuid(videoUuid);
        viewedVideoRepository.deleteByVideoUuid(videoUuid);

        logger.info("Video {} deleted — ratings and view records removed", videoUuid);
        return true;
    }

    @Transactional
    public Optional<Video> hideVideo(UUID videoUuid, UUID moderatorUuid, String reason) {
        Optional<Video> videoOpt = videoRepository.findById(videoUuid);
        if (videoOpt.isEmpty() || videoOpt.get().getStatus() == VideoStatus.DELETED) {
            return Optional.empty();
        }

        Video video = videoOpt.get();
        video.setStatus(VideoStatus.UNDER_REVIEW);
        video.setModeratedByUuid(moderatorUuid);
        video.setModerationReason(reason != null && reason.length() > 500 ? reason.substring(0, 500) : reason);
        video.setModeratedAt(LocalDateTime.now());
        videoRepository.save(video);
        logger.info("Video {} hidden by moderator {}: {}", videoUuid, moderatorUuid, reason);
        return Optional.of(video);
    }

    @Transactional
    public Optional<Video> unhideVideo(UUID videoUuid, UUID moderatorUuid) {
        Optional<Video> videoOpt = videoRepository.findById(videoUuid);
        if (videoOpt.isEmpty() || videoOpt.get().getStatus() == VideoStatus.DELETED) {
            return Optional.empty();
        }

        Video video = videoOpt.get();
        video.setStatus(VideoStatus.ACTIVE);
        video.setModeratedByUuid(moderatorUuid);
        video.setModeratedAt(LocalDateTime.now());
        videoRepository.save(video);
        logger.info("Video {} restored by moderator {}", videoUuid, moderatorUuid);
        return Optional.of(video);
    }

    @Transactional
    public boolean upvoteVideo(UUID videoUuid, UUID userUuid) {
        Optional<Video> videoOpt = videoRepository.findById(videoUuid);
        if (videoOpt.isEmpty()) {
            return false;
        }

        Video video = videoOpt.get();
        Optional<VideoRating> existingRating = videoRatingRepository.findByUserUuidAndVideoUuid(userUuid, videoUuid);

        if (existingRating.isPresent()) {
            VideoRating rating = existingRating.get();
            if (rating.isUpvote()) {
                // Already upvoted — remove vote
                videoRatingRepository.delete(rating);
                video.setUpVotes(video.getUpVotes() - 1);
            } else {
                // Change from downvote to upvote
                rating.setUpvote(true);
                videoRatingRepository.save(rating);
                video.setDownVotes(video.getDownVotes() - 1);
                video.setUpVotes(video.getUpVotes() + 1);
            }
        } else {
            // New upvote
            videoRatingRepository.save(new VideoRating(userUuid, videoUuid, true));
            video.setUpVotes(video.getUpVotes() + 1);
        }

        videoRepository.save(video);
        return true;
    }

    @Transactional
    public boolean downvoteVideo(UUID videoUuid, UUID userUuid) {
        Optional<Video> videoOpt = videoRepository.findById(videoUuid);
        if (videoOpt.isEmpty()) {
            return false;
        }

        Video video = videoOpt.get();
        Optional<VideoRating> existingRating = videoRatingRepository.findByUserUuidAndVideoUuid(userUuid, videoUuid);

        if (existingRating.isPresent()) {
            VideoRating rating = existingRating.get();
            if (!rating.isUpvote()) {
                // Already downvoted — remove vote
                videoRatingRepository.delete(rating);
                video.setDownVotes(video.getDownVotes() - 1);
            } else {
                // Change from upvote to downvote
                rating.setUpvote(false);
                videoRatingRepository.save(rating);
                video.setUpVotes(video.getUpVotes() - 1);
                video.setDownVotes(video.getDownVotes() + 1);
            }
        } else {
            // New downvote
            videoRatingRepository.save(new VideoRating(userUuid, videoUuid, false));
            video.setDownVotes(video.getDownVotes() + 1);
        }

        videoRepository.save(video);
        return true;
    }

    public VideoDTO toDTO(Video video, UUID currentUserUuid) {
        VideoDTO dto = new VideoDTO();
        dto.setUuid(video.getUuid());
        dto.setTitle(video.getTitle());
        dto.setDescription(video.getDescription());
        dto.setUserUuid(video.getUserUuid());
        dto.setUsername(video.getUploaderUsername());
        dto.setQuestUuid(video.getQuestUuid());
        dto.setQuestTitle(video.getQuestTitle());
        dto.setGroupUuid(video.getGroupUuid());
        dto.setUpVotes(video.getUpVotes());
        dto.setDownVotes(video.getDownVotes());
        dto.setViews(video.getViews());
        dto.setComments(video.getComments());
        dto.setStatus(video.getStatus());
        dto.setSecurityLevel(video.getSecurityLevel());
        dto.setDuration(video.getDuration());
        dto.setCreatedAt(video.getCreatedAt());
        dto.setHashtags(video.getHashtags() != null ? new ArrayList<>(video.getHashtags()) : List.of());

        try {
            dto.setVideoUrl(storageService.getVideoUrl(video.getFilePath()));
            if (video.getThumbnailPath() != null) {
                dto.setThumbnailUrl(storageService.getThumbnailUrl(video.getThumbnailPath()));
            }
        } catch (Exception e) {
            logger.error("Failed to get URLs for video: {}", video.getUuid(), e);
        }

        if (currentUserUuid != null) {
            Optional<VideoRating> rating = videoRatingRepository.findByUserUuidAndVideoUuid(currentUserUuid, video.getUuid());
            if (rating.isPresent()) {
                dto.setLikedByUser(rating.get().isUpvote());
                dto.setDislikedByUser(!rating.get().isUpvote());
            }
        }

        return dto;
    }
}