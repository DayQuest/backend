package com.dayquest.userservice.services;

import com.dayquest.common.dto.AuthTokenResponse;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.UserSessionDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.models.UserSession;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.repositories.UserSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserSessionService Unit Tests")
class UserSessionServiceTest {

    @Mock
    private UserSessionRepository sessionRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserServiceJwtService jwtService;

    private UserSessionService sessionService;
    private User user;

    @BeforeEach
    void setUp() {
        sessionService = new UserSessionService(sessionRepository, userRepository, jwtService);
        user = new User();
        user.setUuid(UUID.randomUUID());
        user.setUsername("alice");
        user.setEnabled(true);
        user.setPunishment(Punishments.NONE);
        user.setAuthorities(List.of("ROLE_USER"));
    }

    @Test
    @DisplayName("Creates a session with hashed refresh token and returns token pair")
    void createsSession() {
        when(jwtService.generateTokenPair(eq(user), any(UUID.class)))
                .thenReturn(new AuthTokenResponse("access-1", "refresh-1", 900000L));
        when(jwtService.getRefreshTokenExpiration()).thenReturn(604800000L);
        when(sessionRepository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthTokenResponse tokens = sessionService.createSession(user, "Chrome/120", "10.0.0.1");

        assertEquals("access-1", tokens.getAccessToken());
        assertEquals("refresh-1", tokens.getRefreshToken());
        verify(sessionRepository).save(argThat(s ->
                s.getUserId().equals(user.getUuid())
                        && s.getTokenHash().equals(UserSessionService.sha256Hex("refresh-1"))
                        && "Chrome/120".equals(s.getDeviceInfo())
                        && "10.0.0.1".equals(s.getIpAddress())
                        && s.getRotatedAt() == null
                        && s.getRevokedAt() == null));
    }

    @Test
    @DisplayName("Rotates valid refresh token and preserves token family")
    void rotatesValidRefreshToken() {
        UUID familyId = UUID.randomUUID();
        UserSession existing = UserSession.builder()
                .id(UUID.randomUUID())
                .userId(user.getUuid())
                .tokenFamily(familyId)
                .tokenHash(UserSessionService.sha256Hex("refresh-1"))
                .deviceInfo("Safari")
                .ipAddress("10.0.0.1")
                .createdAt(LocalDateTime.now().minusMinutes(5))
                .lastUsedAt(LocalDateTime.now().minusMinutes(5))
                .expiresAt(LocalDateTime.now().plusDays(7))
                .build();

        when(jwtService.isRefreshToken("refresh-1")).thenReturn(true);
        when(jwtService.isTokenExpired("refresh-1")).thenReturn(false);
        when(sessionRepository.findByTokenHash(UserSessionService.sha256Hex("refresh-1")))
                .thenReturn(Optional.of(existing));
        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(jwtService.generateTokenPair(eq(user), any(UUID.class)))
                .thenReturn(new AuthTokenResponse("access-2", "refresh-2", 900000L));
        when(jwtService.getRefreshTokenExpiration()).thenReturn(604800000L);
        when(sessionRepository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthTokenResponse rotated = sessionService.rotateSession("refresh-1", null, "10.0.0.2");

        assertEquals("access-2", rotated.getAccessToken());
        assertEquals("refresh-2", rotated.getRefreshToken());
        assertNotNull(existing.getRotatedAt());
        verify(sessionRepository, times(2)).save(any(UserSession.class));
        verify(sessionRepository).save(argThat(s ->
                s.getTokenFamily().equals(familyId)
                        && s.getTokenHash().equals(UserSessionService.sha256Hex("refresh-2"))
                        && "Safari".equals(s.getDeviceInfo())
                        && "10.0.0.2".equals(s.getIpAddress())));
    }

    @Test
    @DisplayName("Detects refresh token reuse and revokes the entire token family")
    void detectsReuseAndRevokesFamily() {
        UUID familyId = UUID.randomUUID();
        UserSession rotatedOld = UserSession.builder()
                .id(UUID.randomUUID())
                .userId(user.getUuid())
                .tokenFamily(familyId)
                .tokenHash(UserSessionService.sha256Hex("refresh-1"))
                .createdAt(LocalDateTime.now().minusMinutes(10))
                .lastUsedAt(LocalDateTime.now().minusMinutes(5))
                .expiresAt(LocalDateTime.now().plusDays(7))
                .rotatedAt(LocalDateTime.now().minusMinutes(5))
                .build();
        UserSession activeNew = UserSession.builder()
                .id(UUID.randomUUID())
                .userId(user.getUuid())
                .tokenFamily(familyId)
                .tokenHash(UserSessionService.sha256Hex("refresh-2"))
                .createdAt(LocalDateTime.now().minusMinutes(5))
                .lastUsedAt(LocalDateTime.now().minusMinutes(5))
                .expiresAt(LocalDateTime.now().plusDays(7))
                .build();

        when(jwtService.isRefreshToken("refresh-1")).thenReturn(true);
        when(jwtService.isTokenExpired("refresh-1")).thenReturn(false);
        when(sessionRepository.findByTokenHash(UserSessionService.sha256Hex("refresh-1")))
                .thenReturn(Optional.of(rotatedOld));
        when(sessionRepository.findByTokenFamily(familyId))
                .thenReturn(new ArrayList<>(List.of(rotatedOld, activeNew)));

        assertThrows(InvalidRequestException.class,
                () -> sessionService.rotateSession("refresh-1", "Attacker", "1.2.3.4"));

        assertNotNull(rotatedOld.getRevokedAt());
        assertNotNull(activeNew.getRevokedAt());
        verify(sessionRepository).saveAll(anyList());
    }

    @Test
    @DisplayName("Lists active sessions and marks current session")
    void listsActiveSessions() {
        UUID currentId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        UserSession s1 = UserSession.builder()
                .id(currentId).userId(user.getUuid()).tokenFamily(UUID.randomUUID())
                .tokenHash("h1").deviceInfo("Current").ipAddress("1.1.1.1")
                .createdAt(LocalDateTime.now()).lastUsedAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusDays(7)).build();
        UserSession s2 = UserSession.builder()
                .id(otherId).userId(user.getUuid()).tokenFamily(UUID.randomUUID())
                .tokenHash("h2").deviceInfo("Other").ipAddress("2.2.2.2")
                .createdAt(LocalDateTime.now()).lastUsedAt(LocalDateTime.now().minusHours(1))
                .expiresAt(LocalDateTime.now().plusDays(7)).build();

        when(sessionRepository.findByUserIdAndRotatedAtIsNullAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(
                eq(user.getUuid()), any(LocalDateTime.class)))
                .thenReturn(List.of(s1, s2));

        List<UserSessionDTO> dtos = sessionService.listActiveSessions(user.getUuid(), currentId);

        assertEquals(2, dtos.size());
        assertTrue(dtos.get(0).isCurrent());
        assertFalse(dtos.get(1).isCurrent());
    }

    @Test
    @DisplayName("Revokes all other sessions while preserving current family")
    void revokeAllExceptCurrent() {
        UUID currentId = UUID.randomUUID();
        UUID currentFamily = UUID.randomUUID();
        UUID otherFamily = UUID.randomUUID();

        UserSession current = UserSession.builder()
                .id(currentId).userId(user.getUuid()).tokenFamily(currentFamily)
                .tokenHash("h1").expiresAt(LocalDateTime.now().plusDays(7)).build();
        UserSession other = UserSession.builder()
                .id(UUID.randomUUID()).userId(user.getUuid()).tokenFamily(otherFamily)
                .tokenHash("h2").expiresAt(LocalDateTime.now().plusDays(7)).build();

        when(sessionRepository.findById(currentId)).thenReturn(Optional.of(current));
        when(sessionRepository.findByUserIdAndRevokedAtIsNull(user.getUuid()))
                .thenReturn(List.of(current, other));

        int revoked = sessionService.revokeAllSessions(user.getUuid(), currentId);

        assertEquals(1, revoked);
        assertNull(current.getRevokedAt());
        assertNotNull(other.getRevokedAt());
    }
}
