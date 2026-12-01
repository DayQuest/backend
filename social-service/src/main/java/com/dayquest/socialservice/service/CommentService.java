package com.dayquest.socialservice.service;

import com.dayquest.socialservice.dto.CommentDTO;
import com.dayquest.socialservice.dto.CreateCommentRequest;
import com.dayquest.socialservice.model.Comment;
import com.dayquest.socialservice.model.CommentEntityType;
import com.dayquest.socialservice.repository.CommentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class CommentService {

    private final CommentRepository commentRepository;

    public CommentService(CommentRepository commentRepository) {
        this.commentRepository = commentRepository;
    }

    @Transactional
    public Comment createComment(CreateCommentRequest request, UUID userUuid, String username) {
        Comment comment = new Comment();
        comment.setContent(request.getContent());
        comment.setEntityId(request.getEntityId());
        comment.setEntityType(request.getEntityType());
        comment.setUserUuid(userUuid);
        comment.setUsername(username);

        if (request.getParentCommentId() != null) {
            Optional<Comment> parentOpt = commentRepository.findById(request.getParentCommentId());
            parentOpt.ifPresent(comment::setParentComment);
        }

        return commentRepository.save(comment);
    }

    /**
     * Returns paginated top-level comments, excluding soft-deleted ones.
     */
    public Page<Comment> getComments(UUID entityId, CommentEntityType entityType, Pageable pageable) {
        return getComments(entityId, entityType, pageable, Collections.emptySet());
    }

    /**
     * Returns paginated top-level comments, excluding soft-deleted comments and
     * comments authored by users in {@code hiddenUserUuids} (blocked in either
     * direction).
     */
    public Page<Comment> getComments(UUID entityId, CommentEntityType entityType, Pageable pageable,
                                     Collection<UUID> hiddenUserUuids) {
        if (hiddenUserUuids == null || hiddenUserUuids.isEmpty()) {
            return commentRepository.findByEntityIdAndEntityTypeAndParentCommentIsNullAndDeletedFalse(
                    entityId, entityType, pageable);
        }
        return commentRepository.findByEntityIdAndEntityTypeAndParentCommentIsNullAndDeletedFalseAndUserUuidNotIn(
                entityId, entityType, hiddenUserUuids, pageable);
    }

    public Optional<Comment> getComment(UUID commentId) {
        return commentRepository.findById(commentId);
    }

    public List<Comment> getCommentsByAuthor(UUID userUuid) {
        return commentRepository.findByUserUuidAndDeletedFalseOrderByCreatedAtDesc(userUuid);
    }

    @Transactional
    public boolean updateComment(UUID commentId, String content, UUID userUuid) {
        Optional<Comment> commentOpt = commentRepository.findById(commentId);
        if (commentOpt.isEmpty()) {
            return false;
        }

        Comment comment = commentOpt.get();
        if (!comment.getUserUuid().equals(userUuid)) {
            return false;
        }

        comment.setContent(content);
        commentRepository.save(comment);
        return true;
    }

    /**
     * Soft-deletes a comment for moderation purposes.
     * <p>
     * The comment content is replaced with {@code "[deleted]"} so replies can still render
     * with context, and the {@code deleted} flag is set with a timestamp. The record is
     * permanently hard-deleted by
     * {@link com.dayquest.socialservice.scheduler.CommentCleanupScheduler} after 7 days,
     * which also cascades to any replies.
     */
    @Transactional
    public boolean deleteComment(UUID commentId, UUID userUuid) {
        Optional<Comment> commentOpt = commentRepository.findById(commentId);
        if (commentOpt.isEmpty()) {
            return false;
        }

        Comment comment = commentOpt.get();
        if (!comment.getUserUuid().equals(userUuid)) {
            return false;
        }

        comment.setDeleted(true);
        comment.setDeletedAt(LocalDateTime.now());
        comment.setContent("[deleted]");
        commentRepository.save(comment);
        return true;
    }

    /**
     * Moderator soft-delete: removes the comment from all public threads while
     * keeping a tombstone for replies and recording the moderator audit.
     */
    @Transactional
    public boolean moderateDelete(UUID commentId, UUID moderatorUuid, String reason) {
        Optional<Comment> commentOpt = commentRepository.findById(commentId);
        if (commentOpt.isEmpty()) {
            return false;
        }

        Comment comment = commentOpt.get();
        comment.setDeleted(true);
        comment.setDeletedAt(LocalDateTime.now());
        comment.setContent("[removed by moderator]");
        comment.setModeratedByUuid(moderatorUuid);
        comment.setModerationReason(reason != null && reason.length() > 500 ? reason.substring(0, 500) : reason);
        comment.setModeratedAt(LocalDateTime.now());
        commentRepository.save(comment);
        return true;
    }

    /**
     * Returns the count of non-soft-deleted comments for the given entity.
     */
    public long getCommentCount(UUID entityId, CommentEntityType entityType) {
        return getCommentCount(entityId, entityType, Collections.emptySet());
    }

    /**
     * Returns the count of visible non-deleted comments, excluding authors in
     * {@code hiddenUserUuids}.
     */
    public long getCommentCount(UUID entityId, CommentEntityType entityType,
                                Collection<UUID> hiddenUserUuids) {
        if (hiddenUserUuids == null || hiddenUserUuids.isEmpty()) {
            return commentRepository.countByEntityIdAndEntityTypeAndDeletedFalse(entityId, entityType);
        }
        return commentRepository.countByEntityIdAndEntityTypeAndDeletedFalseAndUserUuidNotIn(
                entityId, entityType, hiddenUserUuids);
    }

    public CommentDTO toDTO(Comment comment) {
        return toDTO(comment, Collections.emptySet());
    }

    /**
     * Maps a comment to a DTO and drops replies written by hidden (blocked)
     * users so a blocked account cannot keep appearing inside a thread.
     */
    public CommentDTO toDTO(Comment comment, Set<UUID> hiddenUserUuids) {
        CommentDTO dto = new CommentDTO();
        dto.setId(comment.getId());
        dto.setContent(comment.getContent());
        dto.setEntityId(comment.getEntityId());
        dto.setEntityType(comment.getEntityType());
        dto.setUserUuid(comment.getUserUuid());
        dto.setUsername(comment.getUsername());
        dto.setCreatedAt(comment.getCreatedAt());
        dto.setUpdatedAt(comment.getUpdatedAt());
        dto.setLikes(comment.getLikes());
        dto.setParentCommentId(comment.getParentComment() != null ? comment.getParentComment().getId() : null);
        dto.setReplies(comment.getReplies().stream()
                .filter(reply -> hiddenUserUuids == null
                        || !hiddenUserUuids.contains(reply.getUserUuid()))
                .map(reply -> toDTO(reply, hiddenUserUuids))
                .collect(Collectors.toList()));
        return dto;
    }
}