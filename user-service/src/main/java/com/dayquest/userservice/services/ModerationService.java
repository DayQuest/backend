package com.dayquest.userservice.services;

import com.dayquest.common.events.ContentModerationEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.userservice.dto.ModerationStatusDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class ModerationService {

    private final UserRepository userRepository;
    private final UserSessionService userSessionService;
    private final LoginAttemptService loginAttemptService;

    public ModerationService(UserRepository userRepository) {
        this(userRepository, null, null);
    }

    @Autowired
    public ModerationService(UserRepository userRepository,
                             UserSessionService userSessionService,
                             LoginAttemptService loginAttemptService) {
        this.userRepository = userRepository;
        this.userSessionService = userSessionService;
        this.loginAttemptService = loginAttemptService;
    }

    @Transactional
    public Optional<ModerationStatusDTO> updatePunishment(UUID targetUuid, Punishments punishment,
                                                          String comment, UUID adminUuid) {
        Optional<User> userOpt = userRepository.findById(targetUuid);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }

        User user = userOpt.get();
        Punishments effective = punishment != null ? punishment : Punishments.NONE;
        user.setPunishment(effective);
        user.setAdminComment(comment);
        user.setPunishmentUpdatedAt(LocalDateTime.now());
        user.setPunishmentUpdatedBy(adminUuid);
        userRepository.save(user);

        boolean banned = effective == Punishments.BANNED || effective == Punishments.TEMP_BANNED;
        if (banned && userSessionService != null) {
            userSessionService.revokeAllSessions(targetUuid, null);
        } else if (effective == Punishments.NONE && loginAttemptService != null) {
            loginAttemptService.clearFailuresForUsername(user.getUsername());
        }
        // A ban also takes the user's videos out of every feed; lifting it brings them back.
        if (banned) {
            publishModeration(ContentModerationEvent.hideUserContent(targetUuid, comment));
        } else if (effective == Punishments.NONE) {
            publishModeration(ContentModerationEvent.restoreUserContent(targetUuid));
        }

        return Optional.of(toDTO(user));
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.amqp.rabbit.core.RabbitTemplate rabbitTemplate;

    private void publishModeration(ContentModerationEvent event) {
        if (rabbitTemplate == null) {
            return;
        }
        try {
            rabbitTemplate.convertAndSend(RabbitMQConstants.VIDEO_EXCHANGE,
                    RabbitMQConstants.MODERATION_ROUTING_KEY, event);
        } catch (Exception e) {
            // The punishment itself is saved; the content step can be redone by re-saving it.
            org.slf4j.LoggerFactory.getLogger(ModerationService.class)
                    .error("Failed to publish {} for user {}", event.getAction(), event.getUserId(), e);
        }
    }

    public Optional<ModerationStatusDTO> getStatus(UUID targetUuid) {
        return userRepository.findById(targetUuid).map(this::toDTO);
    }

    public ModerationStatusDTO toDTO(User user) {
        Punishments punishment = user.getPunishment() != null ? user.getPunishment() : Punishments.NONE;
        TwoFactorMethod twoFactorMethod = user.getTwoFactorMethod() != null
                ? user.getTwoFactorMethod()
                : TwoFactorMethod.NONE;
        return new ModerationStatusDTO(
                user.getUuid(),
                user.getUsername(),
                punishment,
                user.getAdminComment(),
                user.getPunishmentUpdatedAt(),
                user.getPunishmentUpdatedBy(),
                punishment == Punishments.BANNED || punishment == Punishments.TEMP_BANNED,
                user.isTwoFactorEnabled(),
                twoFactorMethod);
    }
}
