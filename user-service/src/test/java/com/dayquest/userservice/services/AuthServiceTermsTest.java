package com.dayquest.userservice.services;

import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthService terms acceptance")
class AuthServiceTermsTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private BetaKeyService betaKeyService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository);
        ReflectionTestUtils.setField(authService, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(authService, "rabbitTemplate", rabbitTemplate);
        ReflectionTestUtils.setField(authService, "betaKeyService", betaKeyService);
        lenient().when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("encoded");
        ReflectionTestUtils.setField(authService, "termsRequired", true);
        ReflectionTestUtils.setField(authService, "currentTermsVersion", "2026-11-30");
    }

    @Test
    @DisplayName("Rejects registration without terms acceptance when required")
    void rejectsMissingAcceptance() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                authService.register(
                        "newuser", "new@example.com", "password123",
                        null, null, null, "127.0.0.1"));

        assertEquals("Terms acceptance required", ex.getMessage());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Stores version, timestamp and IP when accepted")
    void storesAcceptanceAudit() {
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);

        authService.register(
                "newuser", "new@example.com", "password123",
                null, true, "2026-11-30", "203.0.113.7");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertEquals("2026-11-30", saved.getTermsVersion());
        assertNotNull(saved.getTermsAcceptedAt());
        assertTrue(saved.getTermsAcceptedAt().isAfter(before));
        assertEquals("203.0.113.7", saved.getTermsAcceptedIp());
    }

    @Test
    @DisplayName("Rejects an outdated terms version")
    void rejectsOutdatedVersion() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                authService.register(
                        "newuser", "new@example.com", "password123",
                        null, true, "2025-01-01", "127.0.0.1"));

        assertEquals("Terms version is outdated", ex.getMessage());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Allows registration without acceptance when the flag is off")
    void allowsWhenFlagOff() {
        ReflectionTestUtils.setField(authService, "termsRequired", false);

        authService.register(
                "newuser", "new@example.com", "password123",
                null, null, null, "127.0.0.1");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertNull(captor.getValue().getTermsVersion());
    }

    @Test
    @DisplayName("Exposes current terms settings")
    void exposesSettings() {
        assertEquals("2026-11-30", authService.getCurrentTermsVersion());
        assertTrue(authService.isTermsRequired());
    }

    @Test
    @DisplayName("Requires acceptance when the stored version is missing or outdated")
    void requiresAcceptanceForMissingOrOutdated() {
        User user = new User();
        assertTrue(authService.requiresTermsAcceptance(user));

        user.setTermsVersion("2025-01-01");
        assertTrue(authService.requiresTermsAcceptance(user));

        user.setTermsVersion("2026-11-30");
        assertFalse(authService.requiresTermsAcceptance(user));
    }

    @Test
    @DisplayName("Re-acceptance stamps the current version")
    void reAcceptanceStampsVersion() {
        User user = new User();

        authService.acceptTerms(user, "2026-11-30", "198.51.100.4");

        assertEquals("2026-11-30", user.getTermsVersion());
        assertNotNull(user.getTermsAcceptedAt());
        assertEquals("198.51.100.4", user.getTermsAcceptedIp());
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("Re-acceptance rejects an outdated version")
    void reAcceptanceRejectsOutdatedVersion() {
        User user = new User();
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> authService.acceptTerms(user, "2024-01-01", "127.0.0.1"));

        assertEquals("Terms version is outdated", ex.getMessage());
        verify(userRepository, never()).save(any());
    }
}
