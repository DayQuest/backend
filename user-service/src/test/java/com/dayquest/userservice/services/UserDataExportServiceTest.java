package com.dayquest.userservice.services;

import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BadgeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserDataExportService Unit Tests")
class UserDataExportServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private BadgeRepository badgeRepository;
    @Mock
    private FollowService followService;
    @Mock
    private UserSessionService userSessionService;
    @Mock
    private RestTemplate loadBalancedRestTemplate;
    @Mock
    private RestTemplate directRestTemplate;

    private UserDataExportService exportService;
    private User user;

    @BeforeEach
    void setUp() {
        exportService = new UserDataExportService(
                userRepository,
                badgeRepository,
                followService,
                userSessionService,
                loadBalancedRestTemplate,
                directRestTemplate
        );

        user = new User();
        user.setUuid(UUID.randomUUID());
        user.setUsername("alice");
        user.setEmail("alice@dayquest.de");
        user.setPassword("hashed-secret-never-export");
        user.setTwoFactorSecret("encrypted-2fa-secret-never-export");
        user.setVerificationCode("verify-tok");
        user.setPasswordResetToken("reset-tok");
        user.setEnabled(true);
        user.setPunishment(Punishments.NONE);
        user.setTwoFactorEnabled(true);
        user.setTwoFactorMethod(TwoFactorMethod.TOTP);
    }

    @Test
    @DisplayName("Exports account, social, and downstream data without exposing secrets")
    @SuppressWarnings("unchecked")
    void exportsUserDataWithoutSecrets() {
        when(userRepository.findById(user.getUuid())).thenReturn(Optional.of(user));
        when(followService.getFollowerPage(user.getUuid(), 0, 1000))
                .thenReturn(CompletableFuture.completedFuture(List.of()));
        when(followService.getFollowedPage(user.getUuid(), 0, 1000))
                .thenReturn(CompletableFuture.completedFuture(List.of()));
        when(badgeRepository.findBadgeIdsByUserId(user.getUuid())).thenReturn(List.of());
        when(userSessionService.listActiveSessions(user.getUuid(), null)).thenReturn(List.of());

        when(loadBalancedRestTemplate.exchange(
                eq("http://video-service/videos/mine"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(List.of(Map.of("title", "My Quest"))));

        when(loadBalancedRestTemplate.exchange(
                contains("social-service"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(List.of()));

        when(loadBalancedRestTemplate.exchange(
                eq("http://content-service/streaks"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenThrow(new RestClientException("content-service offline"));

        when(loadBalancedRestTemplate.exchange(
                eq("http://content-service/reports/mine"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(List.of()));

        Map<String, Object> result = exportService.exportUserData(user.getUuid()).orElseThrow();

        assertEquals("1.0", result.get("formatVersion"));
        Map<String, Object> account = (Map<String, Object>) result.get("account");
        assertEquals("alice", account.get("username"));
        assertFalse(account.containsKey("password"));
        assertFalse(account.containsKey("twoFactorSecret"));
        assertFalse(account.containsKey("verificationCode"));
        assertFalse(account.containsKey("passwordResetToken"));

        List<?> videos = (List<?>) result.get("videos");
        assertEquals(1, videos.size());

        List<String> partialErrors = (List<String>) result.get("partialErrors");
        assertEquals(List.of("content-service:streaks"), partialErrors);
    }
}
