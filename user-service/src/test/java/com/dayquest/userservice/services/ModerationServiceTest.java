package com.dayquest.userservice.services;

import com.dayquest.userservice.dto.ModerationStatusDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ModerationService")
class ModerationServiceTest {

    @Mock
    private UserRepository userRepository;

    private ModerationService moderationService;

    private UUID targetUuid;
    private UUID adminUuid;
    private User target;

    @BeforeEach
    void setUp() {
        moderationService = new ModerationService(userRepository);
        targetUuid = UUID.randomUUID();
        adminUuid = UUID.randomUUID();
        target = new User();
        target.setUuid(targetUuid);
        target.setUsername("reported-user");
        target.setPunishment(Punishments.NONE);
    }

    @Test
    @DisplayName("Bans a user and records the moderator audit")
    void bansUser() {
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<ModerationStatusDTO> result = moderationService.updatePunishment(
                targetUuid, Punishments.BANNED, "Repeated harassment", adminUuid);

        assertTrue(result.isPresent());
        assertEquals(Punishments.BANNED, result.get().getPunishment());
        assertTrue(result.get().isBanned());
        assertEquals("Repeated harassment", result.get().getAdminComment());
        assertEquals(adminUuid, result.get().getUpdatedBy());
        assertNotNull(result.get().getUpdatedAt());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals(Punishments.BANNED, captor.getValue().getPunishment());
    }

    @Test
    @DisplayName("Warnings do not mark the account as banned")
    void warningIsNotBanned() {
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        ModerationStatusDTO result = moderationService.updatePunishment(
                targetUuid, Punishments.WARNING, "First warning", adminUuid).orElseThrow();

        assertEquals(Punishments.WARNING, result.getPunishment());
        assertFalse(result.isBanned());
    }

    @Test
    @DisplayName("Unban resets punishment to NONE")
    void unbansUser() {
        target.setPunishment(Punishments.BANNED);
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        ModerationStatusDTO result = moderationService.updatePunishment(
                targetUuid, Punishments.NONE, "Appeal accepted", adminUuid).orElseThrow();

        assertEquals(Punishments.NONE, result.getPunishment());
        assertFalse(result.isBanned());
    }

    @Test
    @DisplayName("Returns empty for unknown user")
    void unknownUser() {
        when(userRepository.findById(targetUuid)).thenReturn(Optional.empty());

        assertTrue(moderationService.updatePunishment(
                targetUuid, Punishments.BANNED, null, adminUuid).isEmpty());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Gets moderation status without changing it")
    void getsStatus() {
        target.setPunishment(Punishments.TEMP_BANNED);
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));

        ModerationStatusDTO status = moderationService.getStatus(targetUuid).orElseThrow();

        assertEquals(Punishments.TEMP_BANNED, status.getPunishment());
        assertTrue(status.isBanned());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Revokes sessions on ban and clears login failures on unban")
    void revokesSessionsOnBanAndClearsFailuresOnUnban() {
        UserSessionService sessionService = mock(UserSessionService.class);
        LoginAttemptService attemptService = mock(LoginAttemptService.class);
        ModerationService svc = new ModerationService(userRepository, sessionService, attemptService);

        target.setTwoFactorEnabled(true);
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        ModerationStatusDTO banned = svc.updatePunishment(targetUuid, Punishments.BANNED, "Ban", adminUuid).orElseThrow();
        assertTrue(banned.isTwoFactorEnabled());
        verify(sessionService).revokeAllSessions(targetUuid, null);

        svc.updatePunishment(targetUuid, Punishments.NONE, "Unban", adminUuid);
        verify(attemptService).clearFailuresForUsername("reported-user");
    }

    @Test
    @DisplayName("Ban hides the user's videos, unban restores them, a warning does neither")
    void banAndUnbanPublishContentModeration() {
        org.springframework.amqp.rabbit.core.RabbitTemplate rabbit =
                mock(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        org.springframework.test.util.ReflectionTestUtils.setField(moderationService, "rabbitTemplate", rabbit);
        when(userRepository.findById(targetUuid)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        ArgumentCaptor<com.dayquest.common.events.ContentModerationEvent> events =
                ArgumentCaptor.forClass(com.dayquest.common.events.ContentModerationEvent.class);

        moderationService.updatePunishment(targetUuid, Punishments.BANNED, "Spam", adminUuid);
        moderationService.updatePunishment(targetUuid, Punishments.WARNING, "Careful", adminUuid);
        moderationService.updatePunishment(targetUuid, Punishments.NONE, "Unban", adminUuid);

        verify(rabbit, times(2)).convertAndSend(eq("video.exchange"), eq("moderation.content"), events.capture());
        assertEquals(com.dayquest.common.events.ContentModerationEvent.Action.HIDE_USER_CONTENT,
                events.getAllValues().get(0).getAction());
        assertEquals(targetUuid, events.getAllValues().get(0).getUserId());
        assertEquals(com.dayquest.common.events.ContentModerationEvent.Action.RESTORE_USER_CONTENT,
                events.getAllValues().get(1).getAction());
    }
}
