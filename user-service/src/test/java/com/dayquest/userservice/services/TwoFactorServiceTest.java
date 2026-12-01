package com.dayquest.userservice.services;

import com.dayquest.common.dto.EmailTemplate;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.TwoFactorEnableResponse;
import com.dayquest.userservice.dto.TwoFactorSetupResponse;
import com.dayquest.userservice.enums.TwoFactorChallengePurpose;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.TwoFactorChallenge;
import com.dayquest.userservice.models.TwoFactorRecoveryCode;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.TwoFactorChallengeRepository;
import com.dayquest.userservice.repositories.TwoFactorRecoveryCodeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.utils.TotpUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TwoFactorService Unit Tests")
class TwoFactorServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private TwoFactorChallengeRepository challengeRepository;

    @Mock
    private TwoFactorRecoveryCodeRepository recoveryCodeRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    private TwoFactorCryptoService cryptoService;
    private PasswordEncoder passwordEncoder;
    private TwoFactorService twoFactorService;
    private User user;

    @BeforeEach
    void setUp() {
        cryptoService = new TwoFactorCryptoService("unit-test-2fa-encryption-secret", "fallback");
        passwordEncoder = new BCryptPasswordEncoder();
        twoFactorService = new TwoFactorService(
                userRepository,
                challengeRepository,
                recoveryCodeRepository,
                cryptoService,
                passwordEncoder,
                rabbitTemplate
        );

        user = new User();
        user.setUuid(UUID.randomUUID());
        user.setUsername("alice");
        user.setEmail("alice@dayquest.de");
        user.setPassword(passwordEncoder.encode("secret123"));
        user.setEnabled(true);
    }

    @Test
    @DisplayName("Should setup, enable TOTP, issue 8 recovery codes, and verify login challenge")
    void shouldSetupEnableAndVerifyTotp() {
        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(recoveryCodeRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        TwoFactorSetupResponse setup = twoFactorService.setup(user.getUuid(), TwoFactorMethod.TOTP);
        assertEquals(TwoFactorMethod.TOTP, setup.getMethod());
        assertNotNull(setup.getSecretKey());
        assertTrue(setup.getOtpauthUrl().startsWith("otpauth://totp/"));
        assertFalse(user.isTwoFactorEnabled());

        String validCode = TotpUtil.generateCode(setup.getSecretKey(), Instant.now().getEpochSecond() / 30);
        TwoFactorEnableResponse enable = twoFactorService.enable(user.getUuid(), TwoFactorMethod.TOTP, validCode);
        assertTrue(enable.isEnabled());
        assertEquals(TwoFactorMethod.TOTP, enable.getMethod());
        assertEquals(8, enable.getRecoveryCodes().size());
        assertTrue(user.isTwoFactorEnabled());

        // Create and verify login challenge
        when(challengeRepository.findByUserIdAndPurposeAndUsedFalse(user.getUuid(), TwoFactorChallengePurpose.LOGIN))
                .thenReturn(List.of());
        ArgumentCaptor<TwoFactorChallenge> challengeCaptor = ArgumentCaptor.forClass(TwoFactorChallenge.class);
        when(challengeRepository.save(challengeCaptor.capture())).thenAnswer(inv -> inv.getArgument(0));

        String rawToken = twoFactorService.createLoginChallenge(user);
        TwoFactorChallenge savedChallenge = challengeCaptor.getValue();
        when(challengeRepository.findByTokenHash(TwoFactorService.sha256Hex(rawToken)))
                .thenReturn(Optional.of(savedChallenge));

        User verifiedUser = twoFactorService.verifyLoginChallenge(rawToken, validCode);
        assertEquals(user.getUuid(), verifiedUser.getUuid());
        assertTrue(savedChallenge.isUsed());
    }

    @Test
    @DisplayName("Should setup, enable, resend, and verify Email 2FA")
    void shouldSetupEnableAndVerifyEmail2FA() {
        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(challengeRepository.findByUserIdAndPurposeAndUsedFalse(any(), any())).thenReturn(List.of());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(recoveryCodeRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        ArgumentCaptor<TwoFactorChallenge> challengeCaptor = ArgumentCaptor.forClass(TwoFactorChallenge.class);
        when(challengeRepository.save(challengeCaptor.capture())).thenAnswer(inv -> inv.getArgument(0));
        ArgumentCaptor<EmailTemplate> emailCaptor = ArgumentCaptor.forClass(EmailTemplate.class);

        TwoFactorSetupResponse setup = twoFactorService.setup(user.getUuid(), TwoFactorMethod.EMAIL);
        assertEquals(TwoFactorMethod.EMAIL, setup.getMethod());
        verify(rabbitTemplate).convertAndSend(anyString(), anyString(), emailCaptor.capture());

        String setupOtp = extract6DigitOtp(emailCaptor.getValue().getBody());
        TwoFactorChallenge setupChallenge = challengeCaptor.getValue();
        when(challengeRepository.findTopByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(
                user.getUuid(), TwoFactorChallengePurpose.EMAIL_SETUP))
                .thenReturn(Optional.of(setupChallenge));

        TwoFactorEnableResponse enabled = twoFactorService.enable(user.getUuid(), TwoFactorMethod.EMAIL, setupOtp);
        assertTrue(enabled.isEnabled());
        assertEquals(TwoFactorMethod.EMAIL, enabled.getMethod());

        // Login challenge + resend
        String rawToken = twoFactorService.createLoginChallenge(user);
        TwoFactorChallenge loginChallenge = challengeCaptor.getValue();
        when(challengeRepository.findByTokenHash(TwoFactorService.sha256Hex(rawToken)))
                .thenReturn(Optional.of(loginChallenge));

        twoFactorService.resendLoginCode(rawToken);
        assertEquals(1, loginChallenge.getResendCount());

        verify(rabbitTemplate, times(3)).convertAndSend(anyString(), anyString(), emailCaptor.capture());
        String resentOtp = extract6DigitOtp(emailCaptor.getValue().getBody());

        User verifiedUser = twoFactorService.verifyLoginChallenge(rawToken, resentOtp);
        assertEquals(user.getUuid(), verifiedUser.getUuid());
    }

    @Test
    @DisplayName("Should allow recovery code login and reject invalid code after incrementing attempts")
    void shouldAllowRecoveryCodeAndTrackFailedAttempts() {
        String secret = TotpUtil.generateSecret();
        user.setTwoFactorEnabled(true);
        user.setTwoFactorMethod(TwoFactorMethod.TOTP);
        user.setTwoFactorSecret(cryptoService.encrypt(secret));

        TwoFactorChallenge challenge = TwoFactorChallenge.builder()
                .id(UUID.randomUUID())
                .tokenHash(TwoFactorService.sha256Hex("raw-challenge"))
                .userId(user.getUuid())
                .purpose(TwoFactorChallengePurpose.LOGIN)
                .method(TwoFactorMethod.TOTP)
                .expiresAt(LocalDateTime.now().plusMinutes(5))
                .attempts(0)
                .maxAttempts(5)
                .used(false)
                .build();

        TwoFactorRecoveryCode recoveryCode = TwoFactorRecoveryCode.builder()
                .id(UUID.randomUUID())
                .userId(user.getUuid())
                .codeHash(passwordEncoder.encode("ABCD-2345"))
                .used(false)
                .build();

        when(challengeRepository.findByTokenHash(TwoFactorService.sha256Hex("raw-challenge")))
                .thenReturn(Optional.of(challenge));
        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(recoveryCodeRepository.findByUserIdAndUsedFalse(user.getUuid())).thenReturn(List.of(recoveryCode));

        assertThrows(InvalidRequestException.class,
                () -> twoFactorService.verifyLoginChallenge("raw-challenge", "000000"));
        assertEquals(1, challenge.getAttempts());

        User verified = twoFactorService.verifyLoginChallenge("raw-challenge", "abcd2345");
        assertEquals(user.getUuid(), verified.getUuid());
        assertTrue(recoveryCode.isUsed());
        assertTrue(challenge.isUsed());
    }

    @Test
    @DisplayName("Should disable 2FA with password or valid 2FA code and reject missing/wrong credentials")
    void shouldDisableWithPasswordOrCode() {
        String secret = TotpUtil.generateSecret();
        user.setTwoFactorEnabled(true);
        user.setTwoFactorMethod(TwoFactorMethod.TOTP);
        user.setTwoFactorSecret(cryptoService.encrypt(secret));

        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));

        assertThrows(ResponseStatusException.class,
                () -> twoFactorService.disable(user.getUuid(), "wrong-pass", null));

        twoFactorService.disable(user.getUuid(), "secret123", null);
        assertFalse(user.isTwoFactorEnabled());
        assertEquals(TwoFactorMethod.NONE, user.getTwoFactorMethod());
        assertNull(user.getTwoFactorSecret());
        verify(recoveryCodeRepository).deleteByUserId(user.getUuid());
        verify(challengeRepository).deleteByUserId(user.getUuid());
    }

    @Test
    @DisplayName("Should allow admin to reset 2FA, clear codes/challenges, and revoke sessions")
    void shouldAdminResetTwoFactor() {
        UserSessionService sessionService = mock(UserSessionService.class);
        TwoFactorService svcWithSessions = new TwoFactorService(
                userRepository, challengeRepository, recoveryCodeRepository,
                cryptoService, passwordEncoder, rabbitTemplate, sessionService);

        user.setTwoFactorEnabled(true);
        user.setTwoFactorMethod(TwoFactorMethod.TOTP);
        user.setTwoFactorSecret("encrypted");
        UUID adminId = UUID.randomUUID();

        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        var status = svcWithSessions.adminResetTwoFactor(user.getUuid(), adminId, "Lost phone").orElseThrow();

        assertFalse(status.isTwoFactorEnabled());
        assertEquals(TwoFactorMethod.NONE, status.getTwoFactorMethod());
        assertEquals("2FA reset by admin: Lost phone", status.getAdminComment());
        assertEquals(adminId, status.getUpdatedBy());
        assertFalse(user.isTwoFactorEnabled());
        verify(recoveryCodeRepository).deleteByUserId(user.getUuid());
        verify(challengeRepository).deleteByUserId(user.getUuid());
        verify(sessionService).revokeAllSessions(user.getUuid(), null);
    }

    private String extract6DigitOtp(String html) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(">(\\d{6})<").matcher(html);
        assertTrue(matcher.find(), "Expected 6-digit OTP in email HTML");
        return matcher.group(1);
    }
}
