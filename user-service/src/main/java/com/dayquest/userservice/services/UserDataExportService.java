package com.dayquest.userservice.services;

import com.dayquest.userservice.dto.BadgeDTO;
import com.dayquest.userservice.dto.FollowUserDTO;
import com.dayquest.userservice.dto.UserSessionDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BadgeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserDataExportService {

    private static final Logger logger = LoggerFactory.getLogger(UserDataExportService.class);

    private final UserRepository userRepository;
    private final BadgeRepository badgeRepository;
    private final FollowService followService;
    private final UserSessionService userSessionService;
    private final RestTemplate loadBalancedRestTemplate;
    private final RestTemplate directRestTemplate;

    @Value("${services.video-service.url:}")
    private String videoServiceUrl;

    @Value("${services.social-service.url:}")
    private String socialServiceUrl;

    @Value("${services.content-service.url:}")
    private String contentServiceUrl;

    public UserDataExportService(
            UserRepository userRepository,
            BadgeRepository badgeRepository,
            FollowService followService,
            UserSessionService userSessionService,
            @Qualifier("loadBalancedRestTemplate") RestTemplate loadBalancedRestTemplate,
            @Qualifier("directRestTemplate") RestTemplate directRestTemplate) {
        this.userRepository = userRepository;
        this.badgeRepository = badgeRepository;
        this.followService = followService;
        this.userSessionService = userSessionService;
        this.loadBalancedRestTemplate = loadBalancedRestTemplate;
        this.directRestTemplate = directRestTemplate;
    }

    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> exportUserData(UUID userId) {
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }
        User user = userOpt.get();

        Map<String, Object> account = new LinkedHashMap<>();
        account.put("uuid", user.getUuid());
        account.put("username", user.getUsername());
        account.put("email", user.getEmail());
        account.put("createdAt", user.getCreatedAt());
        account.put("lastLogin", user.getLastLogin());
        account.put("enabled", user.isEnabled());
        account.put("punishment", user.getPunishment() != null ? user.getPunishment() : Punishments.NONE);
        account.put("followersCount", user.getFollowers());
        account.put("termsVersion", user.getTermsVersion());
        account.put("termsAcceptedAt", user.getTermsAcceptedAt());
        account.put("twoFactorEnabled", user.isTwoFactorEnabled());
        account.put("twoFactorMethod", user.getTwoFactorMethod() != null ? user.getTwoFactorMethod() : TwoFactorMethod.NONE);
        account.put("hasProfilePicture", user.getProfilePictureUrl() != null && !user.getProfilePictureUrl().isBlank());

        List<FollowUserDTO> followers = followService != null
                ? followService.getFollowerPage(userId, 0, 1000).join()
                : List.of();
        List<FollowUserDTO> following = followService != null
                ? followService.getFollowedPage(userId, 0, 1000).join()
                : List.of();

        List<UUID> badgeIds = badgeRepository.findBadgeIdsByUserId(userId);
        List<BadgeDTO> badges = badgeIds.isEmpty()
                ? List.of()
                : badgeRepository.findAllById(badgeIds).stream()
                        .map(b -> new BadgeDTO(b.getId(), b.getName(), b.getDescription()))
                        .toList();

        List<UserSessionDTO> activeSessions = userSessionService != null
                ? userSessionService.listActiveSessions(userId, null)
                : List.of();

        List<String> partialErrors = new ArrayList<>();

        List<Object> videos = fetchList(
                videoServiceUrl, "http://video-service", "/videos/mine", userId, "video-service", partialErrors);
        List<Object> comments = fetchList(
                socialServiceUrl, "http://social-service", "/comments/mine", userId, "social-service:comments", partialErrors);
        List<Object> friends = fetchList(
                socialServiceUrl, "http://social-service", "/friends", userId, "social-service:friends", partialErrors);
        List<Object> blockedUsers = fetchList(
                socialServiceUrl, "http://social-service", "/friends/blocked", userId, "social-service:blocked", partialErrors);
        Object streak = fetchObject(
                contentServiceUrl, "http://content-service", "/streaks", userId, "content-service:streaks", partialErrors);
        List<Object> reportsSubmitted = fetchList(
                contentServiceUrl, "http://content-service", "/reports/mine", userId, "content-service:reports", partialErrors);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("formatVersion", "1.0");
        payload.put("exportedAt", Instant.now().toString());
        payload.put("account", account);
        payload.put("followers", followers);
        payload.put("following", following);
        payload.put("badges", badges);
        payload.put("activeSessions", activeSessions);
        payload.put("videos", videos);
        payload.put("comments", comments);
        payload.put("friends", friends);
        payload.put("blockedUsers", blockedUsers);
        payload.put("streak", streak);
        payload.put("reportsSubmitted", reportsSubmitted);
        payload.put("partialErrors", partialErrors);

        return Optional.of(payload);
    }

    private List<Object> fetchList(
            String directBaseUrl,
            String lbBaseUrl,
            String path,
            UUID userId,
            String errorLabel,
            List<String> partialErrors) {
        boolean useDirect = directBaseUrl != null && !directBaseUrl.isBlank();
        String url = (useDirect ? directBaseUrl.replaceAll("/+$", "") : lbBaseUrl) + path;
        RestTemplate client = useDirect ? directRestTemplate : loadBalancedRestTemplate;

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", userId.toString());
        try {
            ResponseEntity<Object> response = client.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<Void>(headers),
                    new ParameterizedTypeReference<>() {
                    });
            Object body = response.getBody();
            if (body instanceof List<?> list) {
                return new ArrayList<>(list);
            }
            if (body instanceof Map<?, ?> map && map.get("content") instanceof List<?> contentList) {
                return new ArrayList<>(contentList);
            }
            return Collections.emptyList();
        } catch (Exception e) {
            logger.warn("Export partial failure for {} ({}): {}", errorLabel, url, e.getMessage());
            partialErrors.add(errorLabel);
            return Collections.emptyList();
        }
    }

    private Object fetchObject(
            String directBaseUrl,
            String lbBaseUrl,
            String path,
            UUID userId,
            String errorLabel,
            List<String> partialErrors) {
        boolean useDirect = directBaseUrl != null && !directBaseUrl.isBlank();
        String url = (useDirect ? directBaseUrl.replaceAll("/+$", "") : lbBaseUrl) + path;
        RestTemplate client = useDirect ? directRestTemplate : loadBalancedRestTemplate;

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", userId.toString());
        try {
            ResponseEntity<Object> response = client.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<Void>(headers),
                    new ParameterizedTypeReference<>() {
                    });
            return response.getBody();
        } catch (Exception e) {
            logger.warn("Export partial failure for {} ({}): {}", errorLabel, url, e.getMessage());
            partialErrors.add(errorLabel);
            return null;
        }
    }
}
