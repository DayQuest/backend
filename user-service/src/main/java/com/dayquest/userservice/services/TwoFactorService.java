package com.dayquest.userservice.services;

import com.dayquest.common.dto.EmailTemplate;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.userservice.dto.ModerationStatusDTO;
import com.dayquest.userservice.dto.TwoFactorEnableResponse;
import com.dayquest.userservice.dto.TwoFactorSetupResponse;
import com.dayquest.userservice.dto.TwoFactorStatusResponse;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorChallengePurpose;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.TwoFactorChallenge;
import com.dayquest.userservice.models.TwoFactorRecoveryCode;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.TwoFactorChallengeRepository;
import com.dayquest.userservice.repositories.TwoFactorRecoveryCodeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.utils.TotpUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class TwoFactorService {

    private static final Logger logger = LoggerFactory.getLogger(TwoFactorService.class);
    private static final String ISSUER = "DayQuest";
    private static final int CHALLENGE_TTL_MINUTES = 5;
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_RESENDS = 3;
    private static final int RECOVERY_CODE_COUNT = 8;
    private static final char[] RECOVERY_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final TwoFactorChallengeRepository challengeRepository;
    private final TwoFactorRecoveryCodeRepository recoveryCodeRepository;
    private final TwoFactorCryptoService cryptoService;
    private final PasswordEncoder passwordEncoder;
    private final RabbitTemplate rabbitTemplate;
    private final UserSessionService userSessionService;

    public TwoFactorService(
            UserRepository userRepository,
            TwoFactorChallengeRepository challengeRepository,
            TwoFactorRecoveryCodeRepository recoveryCodeRepository,
            TwoFactorCryptoService cryptoService,
            PasswordEncoder passwordEncoder,
            RabbitTemplate rabbitTemplate) {
        this(userRepository, challengeRepository, recoveryCodeRepository, cryptoService,
                passwordEncoder, rabbitTemplate, null);
    }

    @Autowired
    public TwoFactorService(
            UserRepository userRepository,
            TwoFactorChallengeRepository challengeRepository,
            TwoFactorRecoveryCodeRepository recoveryCodeRepository,
            TwoFactorCryptoService cryptoService,
            PasswordEncoder passwordEncoder,
            RabbitTemplate rabbitTemplate,
            UserSessionService userSessionService) {
        this.userRepository = userRepository;
        this.challengeRepository = challengeRepository;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.cryptoService = cryptoService;
        this.passwordEncoder = passwordEncoder;
        this.rabbitTemplate = rabbitTemplate;
        this.userSessionService = userSessionService;
    }

    @Transactional(readOnly = true)
    public TwoFactorStatusResponse getStatus(UUID userId) {
        User user = requireUser(userId);
        long remainingCodes = user.isTwoFactorEnabled()
                ? recoveryCodeRepository.countByUserIdAndUsedFalse(userId)
                : 0L;
        return TwoFactorStatusResponse.builder()
                .enabled(user.isTwoFactorEnabled())
                .method(user.getTwoFactorMethod())
                .remainingRecoveryCodes(remainingCodes)
                .build();
    }

    @Transactional
    public TwoFactorSetupResponse setup(UUID userId, TwoFactorMethod requestedMethod) {
        User user = requireUser(userId);
        TwoFactorMethod method = requestedMethod != null ? requestedMethod : TwoFactorMethod.TOTP;
        if (method == TwoFactorMethod.NONE) {
            throw new InvalidRequestException("Two-factor method must be TOTP or EMAIL");
        }

        if (method == TwoFactorMethod.TOTP) {
            String rawSecret = TotpUtil.generateSecret();
            user.setTwoFactorSecret(cryptoService.encrypt(rawSecret));
            userRepository.save(user);
            String otpauthUrl = TotpUtil.buildOtpAuthUri(ISSUER, user.getUsername(), rawSecret);
            return TwoFactorSetupResponse.builder()
                    .method(TwoFactorMethod.TOTP)
                    .secretKey(rawSecret)
                    .otpauthUrl(otpauthUrl)
                    .message("Scan the QR code or enter the secret key in your authenticator app")
                    .build();
        }

        invalidateActiveChallenges(userId, TwoFactorChallengePurpose.EMAIL_SETUP);
        String otp = generateNumericOtp();
        TwoFactorChallenge challenge = TwoFactorChallenge.builder()
                .tokenHash(sha256Hex(generateRawToken()))
                .userId(userId)
                .purpose(TwoFactorChallengePurpose.EMAIL_SETUP)
                .method(TwoFactorMethod.EMAIL)
                .codeHash(passwordEncoder.encode(otp))
                .expiresAt(LocalDateTime.now().plusMinutes(CHALLENGE_TTL_MINUTES))
                .maxAttempts(MAX_ATTEMPTS)
                .build();
        challengeRepository.save(challenge);
        sendOtpEmail(user, otp, "Enable Two-Factor Authentication");

        return TwoFactorSetupResponse.builder()
                .method(TwoFactorMethod.EMAIL)
                .message("Verification code sent to your email")
                .build();
    }

    @Transactional(noRollbackFor = InvalidRequestException.class)
    public TwoFactorEnableResponse enable(UUID userId, TwoFactorMethod requestedMethod, String rawCode) {
        User user = requireUser(userId);
        TwoFactorMethod method = resolveEnableMethod(userId, requestedMethod);
        String code = normalizeInput(rawCode);

        if (method == TwoFactorMethod.TOTP) {
            if (user.getTwoFactorSecret() == null || user.getTwoFactorSecret().isBlank()) {
                throw new InvalidRequestException("Two-factor setup has not been started");
            }
            String decryptedSecret = cryptoService.decrypt(user.getTwoFactorSecret());
            if (!TotpUtil.verifyCode(decryptedSecret, code, Instant.now())) {
                throw new InvalidRequestException("Invalid verification code");
            }
        } else if (method == TwoFactorMethod.EMAIL) {
            TwoFactorChallenge challenge = challengeRepository
                    .findTopByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(
                            userId, TwoFactorChallengePurpose.EMAIL_SETUP)
                    .orElseThrow(() -> new InvalidRequestException("No active email verification challenge"));
            verifyChallengeCode(challenge, code);
            user.setTwoFactorSecret(null);
        } else {
            throw new InvalidRequestException("Two-factor method must be TOTP or EMAIL");
        }

        user.setTwoFactorEnabled(true);
        user.setTwoFactorMethod(method);
        userRepository.save(user);

        List<String> recoveryCodes = replaceRecoveryCodes(userId);
        return TwoFactorEnableResponse.builder()
                .enabled(true)
                .method(method)
                .recoveryCodes(recoveryCodes)
                .build();
    }

    @Transactional
    public String createLoginChallenge(User user) {
        if (!user.isTwoFactorEnabled() || user.getTwoFactorMethod() == TwoFactorMethod.NONE) {
            throw new InvalidRequestException("Two-factor authentication is not enabled");
        }

        invalidateActiveChallenges(user.getUuid(), TwoFactorChallengePurpose.LOGIN);

        String rawToken = generateRawToken();
        TwoFactorChallenge.TwoFactorChallengeBuilder builder = TwoFactorChallenge.builder()
                .tokenHash(sha256Hex(rawToken))
                .userId(user.getUuid())
                .purpose(TwoFactorChallengePurpose.LOGIN)
                .method(user.getTwoFactorMethod())
                .expiresAt(LocalDateTime.now().plusMinutes(CHALLENGE_TTL_MINUTES))
                .maxAttempts(MAX_ATTEMPTS);

        if (user.getTwoFactorMethod() == TwoFactorMethod.EMAIL) {
            String otp = generateNumericOtp();
            builder.codeHash(passwordEncoder.encode(otp));
            sendOtpEmail(user, otp, "Your DayQuest Login Code");
        }

        challengeRepository.save(builder.build());
        return rawToken;
    }

    @Transactional(noRollbackFor = InvalidRequestException.class)
    public User verifyLoginChallenge(String rawChallengeToken, String rawCode) {
        if (rawChallengeToken == null || rawChallengeToken.isBlank() || rawCode == null || rawCode.isBlank()) {
            throw new InvalidRequestException("Challenge token and verification code are required");
        }

        TwoFactorChallenge challenge = challengeRepository.findByTokenHash(sha256Hex(rawChallengeToken.trim()))
                .orElseThrow(() -> new InvalidRequestException("Invalid or expired two-factor challenge"));

        if (challenge.getPurpose() != TwoFactorChallengePurpose.LOGIN
                || challenge.isUsed()
                || challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidRequestException("Invalid or expired two-factor challenge");
        }

        if (challenge.getAttempts() >= challenge.getMaxAttempts()) {
            throw new InvalidRequestException("Too many invalid attempts; please log in again");
        }

        challenge.setAttempts(challenge.getAttempts() + 1);
        challengeRepository.save(challenge);

        User user = requireUser(challenge.getUserId());
        String code = normalizeInput(rawCode);
        boolean verified = false;

        if (challenge.getMethod() == TwoFactorMethod.TOTP && user.getTwoFactorSecret() != null) {
            String decryptedSecret = cryptoService.decrypt(user.getTwoFactorSecret());
            verified = TotpUtil.verifyCode(decryptedSecret, code, Instant.now());
        } else if (challenge.getMethod() == TwoFactorMethod.EMAIL && challenge.getCodeHash() != null) {
            verified = passwordEncoder.matches(code, challenge.getCodeHash());
        }

        if (!verified) {
            verified = consumeRecoveryCode(user.getUuid(), code);
        }

        if (!verified) {
            throw new InvalidRequestException("Invalid two-factor verification code");
        }

        challenge.setUsed(true);
        challengeRepository.save(challenge);
        // Initialize lazy authorities before returning User outside transaction
        if (user.getAuthorities() != null) {
            user.getAuthorities().size();
        }
        return user;
    }

    @Transactional
    public void resendLoginCode(String rawChallengeToken) {
        if (rawChallengeToken == null || rawChallengeToken.isBlank()) {
            throw new InvalidRequestException("Challenge token is required");
        }

        TwoFactorChallenge challenge = challengeRepository.findByTokenHash(sha256Hex(rawChallengeToken.trim()))
                .orElseThrow(() -> new InvalidRequestException("Invalid or expired two-factor challenge"));

        if (challenge.getPurpose() != TwoFactorChallengePurpose.LOGIN
                || challenge.getMethod() != TwoFactorMethod.EMAIL
                || challenge.isUsed()
                || challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidRequestException("Invalid or expired email two-factor challenge");
        }

        if (challenge.getResendCount() >= MAX_RESENDS) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Maximum resend attempts reached");
        }

        User user = requireUser(challenge.getUserId());
        String otp = generateNumericOtp();
        challenge.setCodeHash(passwordEncoder.encode(otp));
        challenge.setResendCount(challenge.getResendCount() + 1);
        challenge.setExpiresAt(LocalDateTime.now().plusMinutes(CHALLENGE_TTL_MINUTES));
        challengeRepository.save(challenge);

        sendOtpEmail(user, otp, "Your DayQuest Login Code");
    }

    @Transactional
    public void requestDisableEmailCode(UUID userId) {
        User user = requireUser(userId);
        if (!user.isTwoFactorEnabled() || user.getTwoFactorMethod() != TwoFactorMethod.EMAIL) {
            throw new InvalidRequestException("Email two-factor authentication is not active");
        }

        invalidateActiveChallenges(userId, TwoFactorChallengePurpose.DISABLE);
        String otp = generateNumericOtp();
        TwoFactorChallenge challenge = TwoFactorChallenge.builder()
                .tokenHash(sha256Hex(generateRawToken()))
                .userId(userId)
                .purpose(TwoFactorChallengePurpose.DISABLE)
                .method(TwoFactorMethod.EMAIL)
                .codeHash(passwordEncoder.encode(otp))
                .expiresAt(LocalDateTime.now().plusMinutes(CHALLENGE_TTL_MINUTES))
                .maxAttempts(MAX_ATTEMPTS)
                .build();
        challengeRepository.save(challenge);
        sendOtpEmail(user, otp, "Disable Two-Factor Authentication");
    }

    @Transactional(noRollbackFor = InvalidRequestException.class)
    public void disable(UUID userId, String password, String code) {
        User user = requireUser(userId);
        if (!user.isTwoFactorEnabled()) {
            throw new InvalidRequestException("Two-factor authentication is not enabled");
        }

        verifyPasswordOrTwoFactorCode(user, password, code, TwoFactorChallengePurpose.DISABLE);

        user.setTwoFactorEnabled(false);
        user.setTwoFactorMethod(TwoFactorMethod.NONE);
        user.setTwoFactorSecret(null);
        userRepository.save(user);

        recoveryCodeRepository.deleteByUserId(userId);
        challengeRepository.deleteByUserId(userId);
    }

    @Transactional
    public Optional<ModerationStatusDTO> adminResetTwoFactor(UUID targetUserId, UUID adminId, String reason) {
        Optional<User> userOpt = userRepository.findById(targetUserId);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }
        User user = userOpt.get();
        user.setTwoFactorEnabled(false);
        user.setTwoFactorMethod(TwoFactorMethod.NONE);
        user.setTwoFactorSecret(null);

        String auditNote = (reason != null && !reason.isBlank())
                ? "2FA reset by admin: " + reason.trim()
                : "2FA reset by admin";
        if (auditNote.length() > 255) {
            auditNote = auditNote.substring(0, 255);
        }
        user.setAdminComment(auditNote);
        user.setPunishmentUpdatedAt(LocalDateTime.now());
        user.setPunishmentUpdatedBy(adminId);
        userRepository.save(user);

        recoveryCodeRepository.deleteByUserId(targetUserId);
        challengeRepository.deleteByUserId(targetUserId);
        if (userSessionService != null) {
            userSessionService.revokeAllSessions(targetUserId, null);
        }

        Punishments punishment = user.getPunishment() != null ? user.getPunishment() : Punishments.NONE;
        return Optional.of(new ModerationStatusDTO(
                user.getUuid(),
                user.getUsername(),
                punishment,
                user.getAdminComment(),
                user.getPunishmentUpdatedAt(),
                user.getPunishmentUpdatedBy(),
                punishment == Punishments.BANNED || punishment == Punishments.TEMP_BANNED,
                false,
                TwoFactorMethod.NONE));
    }

    @Transactional(noRollbackFor = InvalidRequestException.class)
    public List<String> regenerateRecoveryCodes(UUID userId, String password, String code) {
        User user = requireUser(userId);
        if (!user.isTwoFactorEnabled()) {
            throw new InvalidRequestException("Two-factor authentication is not enabled");
        }

        verifyPasswordOrTwoFactorCode(user, password, code, TwoFactorChallengePurpose.DISABLE);
        return replaceRecoveryCodes(userId);
    }

    private void verifyPasswordOrTwoFactorCode(
            User user, String password, String rawCode, TwoFactorChallengePurpose emailPurpose) {
        boolean hasPassword = password != null && !password.isBlank();
        boolean hasCode = rawCode != null && !rawCode.isBlank();

        if (!hasPassword && !hasCode) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Password or verification code is required");
        }

        if (hasPassword && passwordEncoder.matches(password, user.getPassword())) {
            return;
        }

        if (hasCode) {
            String code = normalizeInput(rawCode);
            if (user.getTwoFactorMethod() == TwoFactorMethod.TOTP && user.getTwoFactorSecret() != null) {
                String secret = cryptoService.decrypt(user.getTwoFactorSecret());
                if (TotpUtil.verifyCode(secret, code, Instant.now())) {
                    return;
                }
            } else if (user.getTwoFactorMethod() == TwoFactorMethod.EMAIL) {
                Optional<TwoFactorChallenge> challengeOpt = challengeRepository
                        .findTopByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(user.getUuid(), emailPurpose);
                if (challengeOpt.isPresent()) {
                    TwoFactorChallenge challenge = challengeOpt.get();
                    if (!challenge.getExpiresAt().isBefore(LocalDateTime.now())
                            && challenge.getAttempts() < challenge.getMaxAttempts()) {
                        challenge.setAttempts(challenge.getAttempts() + 1);
                        if (challenge.getCodeHash() != null && passwordEncoder.matches(code, challenge.getCodeHash())) {
                            challenge.setUsed(true);
                            challengeRepository.save(challenge);
                            return;
                        }
                        challengeRepository.save(challenge);
                    }
                }
            }
            if (consumeRecoveryCode(user.getUuid(), code)) {
                return;
            }
        }

        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid password or verification code");
    }

    private TwoFactorMethod resolveEnableMethod(UUID userId, TwoFactorMethod requestedMethod) {
        if (requestedMethod != null) {
            return requestedMethod;
        }
        Optional<TwoFactorChallenge> activeEmailSetup = challengeRepository
                .findTopByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(
                        userId, TwoFactorChallengePurpose.EMAIL_SETUP);
        return activeEmailSetup.isPresent() ? TwoFactorMethod.EMAIL : TwoFactorMethod.TOTP;
    }

    private void verifyChallengeCode(TwoFactorChallenge challenge, String code) {
        if (challenge.isUsed() || challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidRequestException("Verification code has expired");
        }
        if (challenge.getAttempts() >= challenge.getMaxAttempts()) {
            throw new InvalidRequestException("Too many invalid verification attempts");
        }

        challenge.setAttempts(challenge.getAttempts() + 1);
        boolean matches = challenge.getCodeHash() != null && passwordEncoder.matches(code, challenge.getCodeHash());
        if (!matches) {
            challengeRepository.save(challenge);
            throw new InvalidRequestException("Invalid verification code");
        }
        challenge.setUsed(true);
        challengeRepository.save(challenge);
    }

    private boolean consumeRecoveryCode(UUID userId, String rawInput) {
        String normalized = normalizeRecoveryCode(rawInput);
        if (normalized == null) {
            return false;
        }
        List<TwoFactorRecoveryCode> unusedCodes = recoveryCodeRepository.findByUserIdAndUsedFalse(userId);
        for (TwoFactorRecoveryCode recoveryCode : unusedCodes) {
            if (passwordEncoder.matches(normalized, recoveryCode.getCodeHash())) {
                recoveryCode.setUsed(true);
                recoveryCode.setUsedAt(LocalDateTime.now());
                recoveryCodeRepository.save(recoveryCode);
                return true;
            }
        }
        return false;
    }

    private List<String> replaceRecoveryCodes(UUID userId) {
        recoveryCodeRepository.deleteByUserId(userId);
        List<String> plaintextCodes = new ArrayList<>(RECOVERY_CODE_COUNT);
        List<TwoFactorRecoveryCode> entities = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            String formatted = generateRecoveryCode();
            plaintextCodes.add(formatted);
            entities.add(TwoFactorRecoveryCode.builder()
                    .userId(userId)
                    .codeHash(passwordEncoder.encode(formatted))
                    .used(false)
                    .build());
        }
        recoveryCodeRepository.saveAll(entities);
        return plaintextCodes;
    }

    private void invalidateActiveChallenges(UUID userId, TwoFactorChallengePurpose purpose) {
        List<TwoFactorChallenge> active = challengeRepository.findByUserIdAndPurposeAndUsedFalse(userId, purpose);
        if (!active.isEmpty()) {
            for (TwoFactorChallenge c : active) {
                c.setUsed(true);
            }
            challengeRepository.saveAll(active);
        }
    }

    private User requireUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new InvalidRequestException("User not found"));
    }

    private void sendOtpEmail(User user, String otp, String subject) {
        String htmlBody = "<html><body style=\"font-family: Arial, sans-serif;\">"
                + "<div style=\"background-color: #f5f5f5; padding: 20px; text-align: center;\">"
                + "<h2 style=\"color: #333;\">" + subject + "</h2>"
                + "<p style=\"font-size: 16px;\">Your 6-digit DayQuest verification code is:</p>"
                + "<div style=\"background-color: #fff; padding: 16px 28px; border-radius: 8px; display: inline-block; margin: 16px 0; font-size: 28px; letter-spacing: 6px; font-weight: bold;\">"
                + otp
                + "</div>"
                + "<p style=\"font-size: 14px; color: #777;\">This code expires in " + CHALLENGE_TTL_MINUTES + " minutes.</p>"
                + "</div></body></html>";

        EmailTemplate template = new EmailTemplate();
        template.setTo(user.getEmail());
        template.setSubject(subject);
        template.setBody(htmlBody);

        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConstants.NOTIFICATION_EXCHANGE,
                    RabbitMQConstants.EMAIL_ROUTING_KEY,
                    template);
        } catch (Exception e) {
            logger.error("Failed to send 2FA email to {}: {}", user.getEmail(), e.getMessage());
            throw new IllegalStateException("Failed to send two-factor verification email", e);
        }
    }

    private String generateRawToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String generateNumericOtp() {
        int value = RANDOM.nextInt(1_000_000);
        return String.format(Locale.ROOT, "%06d", value);
    }

    private String generateRecoveryCode() {
        StringBuilder builder = new StringBuilder(9);
        for (int i = 0; i < 8; i++) {
            if (i == 4) {
                builder.append('-');
            }
            builder.append(RECOVERY_CHARS[RANDOM.nextInt(RECOVERY_CHARS.length)]);
        }
        return builder.toString();
    }

    private String normalizeInput(String raw) {
        return raw == null ? "" : raw.trim();
    }

    private String normalizeRecoveryCode(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (cleaned.length() != 8) {
            return null;
        }
        return cleaned.substring(0, 4) + "-" + cleaned.substring(4, 8);
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
