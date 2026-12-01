package com.dayquest.userservice.services;

import com.dayquest.common.dto.AuthTokenResponse;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.UserSessionDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.models.UserSession;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.repositories.UserSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class UserSessionService {

    private static final Logger logger = LoggerFactory.getLogger(UserSessionService.class);
    private static final int MAX_DEVICE_INFO_LEN = 255;
    private static final int MAX_IP_LEN = 64;

    private final UserSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final UserServiceJwtService jwtService;

    public UserSessionService(
            UserSessionRepository sessionRepository,
            UserRepository userRepository,
            UserServiceJwtService jwtService) {
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthTokenResponse createSession(User user, String deviceInfo, String ipAddress) {
        UUID sessionId = UUID.randomUUID();
        UUID tokenFamily = UUID.randomUUID();
        AuthTokenResponse tokens = jwtService.generateTokenPair(user, sessionId);

        LocalDateTime now = LocalDateTime.now();
        UserSession session = UserSession.builder()
                .id(sessionId)
                .userId(user.getUuid())
                .tokenFamily(tokenFamily)
                .tokenHash(sha256Hex(tokens.getRefreshToken()))
                .deviceInfo(sanitize(deviceInfo, MAX_DEVICE_INFO_LEN))
                .ipAddress(sanitize(ipAddress, MAX_IP_LEN))
                .createdAt(now)
                .lastUsedAt(now)
                .expiresAt(computeExpiry(now))
                .build();

        sessionRepository.save(session);
        return tokens;
    }

    @Transactional(noRollbackFor = InvalidRequestException.class)
    public AuthTokenResponse rotateSession(String rawRefreshToken, String deviceInfo, String ipAddress) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidRequestException("Invalid or expired refresh token");
        }
        String trimmedToken = rawRefreshToken.trim();
        if (!jwtService.isRefreshToken(trimmedToken) || jwtService.isTokenExpired(trimmedToken)) {
            throw new InvalidRequestException("Invalid or expired refresh token");
        }

        UserSession existing = sessionRepository.findByTokenHash(sha256Hex(trimmedToken))
                .orElseThrow(() -> new InvalidRequestException("Invalid or expired refresh token"));

        LocalDateTime now = LocalDateTime.now();

        if (existing.getRotatedAt() != null) {
            revokeFamily(existing.getTokenFamily(), now);
            logger.warn("Refresh token reuse detected for user {} in token family {}; revoked family",
                    existing.getUserId(), existing.getTokenFamily());
            throw new InvalidRequestException("Refresh token reuse detected; session revoked");
        }

        if (existing.getRevokedAt() != null || existing.getExpiresAt().isBefore(now)) {
            throw new InvalidRequestException("Invalid or expired refresh token");
        }

        User user = userRepository.findById(existing.getUserId()).orElse(null);
        if (user == null
                || !user.isEnabled()
                || user.getPunishment() == Punishments.BANNED
                || user.getPunishment() == Punishments.TEMP_BANNED) {
            revokeFamily(existing.getTokenFamily(), now);
            throw new InvalidRequestException("Account is not active");
        }

        if (user.getAuthorities() != null) {
            user.getAuthorities().size();
        }

        existing.setRotatedAt(now);
        existing.setLastUsedAt(now);
        sessionRepository.save(existing);

        UUID nextSessionId = UUID.randomUUID();
        AuthTokenResponse nextTokens = jwtService.generateTokenPair(user, nextSessionId);

        String effectiveDevice = sanitize(deviceInfo, MAX_DEVICE_INFO_LEN);
        if (effectiveDevice == null) {
            effectiveDevice = existing.getDeviceInfo();
        }
        String effectiveIp = sanitize(ipAddress, MAX_IP_LEN);
        if (effectiveIp == null) {
            effectiveIp = existing.getIpAddress();
        }

        UserSession replacement = UserSession.builder()
                .id(nextSessionId)
                .userId(user.getUuid())
                .tokenFamily(existing.getTokenFamily())
                .tokenHash(sha256Hex(nextTokens.getRefreshToken()))
                .deviceInfo(effectiveDevice)
                .ipAddress(effectiveIp)
                .createdAt(now)
                .lastUsedAt(now)
                .expiresAt(computeExpiry(now))
                .build();
        sessionRepository.save(replacement);

        return nextTokens;
    }

    @Transactional(readOnly = true)
    public List<UserSessionDTO> listActiveSessions(UUID userId, UUID currentSessionId) {
        LocalDateTime now = LocalDateTime.now();
        return sessionRepository
                .findByUserIdAndRotatedAtIsNullAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(userId, now)
                .stream()
                .map(s -> UserSessionDTO.builder()
                        .id(s.getId())
                        .deviceInfo(s.getDeviceInfo())
                        .ipAddress(s.getIpAddress())
                        .createdAt(s.getCreatedAt())
                        .lastUsedAt(s.getLastUsedAt())
                        .expiresAt(s.getExpiresAt())
                        .current(currentSessionId != null && currentSessionId.equals(s.getId()))
                        .build())
                .toList();
    }

    @Transactional
    public boolean revokeSession(UUID userId, UUID sessionId) {
        if (userId == null || sessionId == null) {
            return false;
        }
        Optional<UserSession> sessionOpt = sessionRepository.findById(sessionId);
        if (sessionOpt.isEmpty()) {
            return false;
        }
        UserSession session = sessionOpt.get();
        if (!userId.equals(session.getUserId())) {
            return false;
        }
        revokeFamily(session.getTokenFamily(), LocalDateTime.now());
        return true;
    }

    @Transactional
    public void revokeByRefreshTokenOrSessionId(UUID userId, String rawRefreshToken, UUID sessionId) {
        if (userId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            sessionRepository.findByTokenHash(sha256Hex(rawRefreshToken.trim()))
                    .filter(s -> userId.equals(s.getUserId()))
                    .ifPresent(s -> revokeFamily(s.getTokenFamily(), now));
        }
        if (sessionId != null) {
            sessionRepository.findById(sessionId)
                    .filter(s -> userId.equals(s.getUserId()))
                    .ifPresent(s -> revokeFamily(s.getTokenFamily(), now));
        }
    }

    @Transactional
    public int revokeAllSessions(UUID userId, UUID exceptSessionId) {
        if (userId == null) {
            return 0;
        }
        UUID exceptFamily = null;
        if (exceptSessionId != null) {
            exceptFamily = sessionRepository.findById(exceptSessionId)
                    .filter(s -> userId.equals(s.getUserId()))
                    .map(UserSession::getTokenFamily)
                    .orElse(null);
        }

        LocalDateTime now = LocalDateTime.now();
        List<UserSession> unrevoked = sessionRepository.findByUserIdAndRevokedAtIsNull(userId);
        Set<UUID> revokedFamilies = new HashSet<>();
        int revokedActiveCount = 0;

        for (UserSession session : unrevoked) {
            if (exceptFamily != null && exceptFamily.equals(session.getTokenFamily())) {
                continue;
            }
            if (session.getRotatedAt() == null && session.getExpiresAt().isAfter(now)) {
                revokedActiveCount++;
            }
            session.setRevokedAt(now);
            revokedFamilies.add(session.getTokenFamily());
        }

        if (!unrevoked.isEmpty()) {
            sessionRepository.saveAll(unrevoked);
        }
        logger.debug("Revoked {} active sessions ({} families) for user {}",
                revokedActiveCount, revokedFamilies.size(), userId);
        return revokedActiveCount;
    }

    private void revokeFamily(UUID tokenFamily, LocalDateTime now) {
        List<UserSession> familySessions = sessionRepository.findByTokenFamily(tokenFamily);
        boolean modified = false;
        for (UserSession s : familySessions) {
            if (s.getRevokedAt() == null) {
                s.setRevokedAt(now);
                modified = true;
            }
        }
        if (modified) {
            sessionRepository.saveAll(familySessions);
        }
    }

    private LocalDateTime computeExpiry(LocalDateTime from) {
        long refreshMs = jwtService.getRefreshTokenExpiration();
        if (refreshMs <= 0) {
            refreshMs = 604_800_000L;
        }
        return from.plusNanos(refreshMs * 1_000_000L);
    }

    private static String sanitize(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
