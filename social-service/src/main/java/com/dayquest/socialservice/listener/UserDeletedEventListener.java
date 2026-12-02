package com.dayquest.socialservice.listener;

import com.dayquest.common.events.UserDeletedEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.socialservice.repository.CommentRepository;
import com.dayquest.socialservice.repository.FriendshipRepository;
import com.dayquest.socialservice.repository.UserBlockRepository;
import com.dayquest.socialservice.service.GroupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listens for user deleted events and cleans up all user-related social data (comments, etc.).
 */
@Component
public class UserDeletedEventListener {

    private static final Logger logger = LoggerFactory.getLogger(UserDeletedEventListener.class);

    private final CommentRepository commentRepository;
    private final FriendshipRepository friendshipRepository;
    private final UserBlockRepository userBlockRepository;
    private final GroupService groupService;

    public UserDeletedEventListener(CommentRepository commentRepository,
                                    FriendshipRepository friendshipRepository,
                                    UserBlockRepository userBlockRepository,
                                    GroupService groupService) {
        this.commentRepository = commentRepository;
        this.friendshipRepository = friendshipRepository;
        this.userBlockRepository = userBlockRepository;
        this.groupService = groupService;
    }

    @RabbitListener(queues = RabbitMQConstants.USER_DELETED_SOCIAL_QUEUE)
    @Transactional
    public void handleUserDeletedEvent(UserDeletedEvent event) {
        logger.info("Received UserDeletedEvent for user: {} ({})", event.getUsername(), event.getUserId());

        try {
            // Delete all comments made by this user
            commentRepository.deleteByUserUuid(event.getUserId());
            logger.info("Deleted all comments for user: {}", event.getUserId());

            // Remove friend requests / accepted friendships in both directions
            int friendships = friendshipRepository.deleteAllForUser(event.getUserId());
            logger.info("Deleted {} friendships for user: {}", friendships, event.getUserId());

            // Remove blocks in both directions
            int blocks = userBlockRepository.deleteAllForUser(event.getUserId());
            logger.info("Deleted {} blocks for user: {}", blocks, event.getUserId());

            // Leave every group (ownership passes on, empty groups go) and drop invites
            groupService.removeUserEverywhere(event.getUserId());

            logger.info("Successfully cleaned up all social data for user: {} ({})",
                    event.getUsername(), event.getUserId());

        } catch (Exception e) {
            logger.error("Error cleaning up social data for user: {} - {}", event.getUserId(), e.getMessage(), e);
            throw e; // Re-throw to trigger retry/DLQ
        }
    }
}

