package com.dayquest.questservice.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Asks social-service whether a user belongs to a friend group, and with which role.
 *
 * <p>Fails closed: if social-service cannot be reached, the request is refused
 * with 503 rather than letting group content leak.</p>
 */
@Service
public class GroupMembershipClient {

    public enum Role { OWNER, MEMBER }

    private static final Logger logger = LoggerFactory.getLogger(GroupMembershipClient.class);
    private static final long CACHE_TTL_MS = 5_000L;
    private static final int MAX_CACHE_ENTRIES = 10_000;

    private record Key(UUID groupId, UUID userId) {
    }

    private record Cached(Optional<Role> role, long expiresAt) {
    }

    private final RestTemplate loadBalancedRestTemplate;
    private final RestTemplate directRestTemplate;
    private final ConcurrentHashMap<Key, Cached> cache = new ConcurrentHashMap<>();

    @Value("${services.social-service.url:}")
    private String socialServiceUrl;

    public GroupMembershipClient(
            RestTemplate loadBalancedRestTemplate,
            @Qualifier("directRestTemplate") RestTemplate directRestTemplate) {
        this.loadBalancedRestTemplate = loadBalancedRestTemplate;
        this.directRestTemplate = directRestTemplate;
    }

    /** The user's role in the group, or empty when they are not a member. */
    public Optional<Role> roleOf(UUID groupId, UUID userId) {
        if (groupId == null || userId == null) {
            return Optional.empty();
        }
        Key key = new Key(groupId, userId);
        long now = System.currentTimeMillis();
        Cached cached = cache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.role();
        }

        boolean useDirectUrl = socialServiceUrl != null && !socialServiceUrl.isBlank();
        String baseUrl = useDirectUrl ? socialServiceUrl.replaceAll("/+$", "") : "http://social-service";
        String url = baseUrl + "/groups/" + groupId + "/membership";
        RestTemplate client = useDirectUrl ? directRestTemplate : loadBalancedRestTemplate;

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", userId.toString());

        Optional<Role> role;
        try {
            ResponseEntity<Map> response = client.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Object raw = response.getBody() != null ? response.getBody().get("role") : null;
            role = raw != null ? Optional.of(Role.valueOf(raw.toString())) : Optional.empty();
        } catch (HttpClientErrorException.NotFound notMember) {
            role = Optional.empty();
        } catch (Exception e) {
            logger.warn("Group membership check failed for group {} user {}: {}", groupId, userId, e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Group check unavailable");
        }

        cache.put(key, new Cached(role, now + CACHE_TTL_MS));
        if (cache.size() > MAX_CACHE_ENTRIES) {
            cache.clear();
        }
        return role;
    }

    /** The user's role; 404 if they are not a member (no existence leak). */
    public Role requireMember(UUID groupId, UUID userId) {
        return roleOf(groupId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found"));
    }
}
