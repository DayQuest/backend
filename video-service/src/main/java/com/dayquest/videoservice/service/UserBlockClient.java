package com.dayquest.videoservice.service;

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
import org.springframework.web.client.RestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves the set of users whose videos must be hidden from a viewer
 * (people they blocked and people who blocked them).
 *
 * <p>Fails open: if social-service is unavailable, the feed is served
 * unfiltered rather than returning an error.</p>
 */
@Service
public class UserBlockClient {

    private static final Logger logger = LoggerFactory.getLogger(UserBlockClient.class);
    private static final long CACHE_TTL_MS = 3_000L;
    private static final int MAX_CACHE_ENTRIES = 10_000;

    private record CachedIds(Set<UUID> ids, long expiresAt) {
    }

    private final RestTemplate loadBalancedRestTemplate;
    private final RestTemplate directRestTemplate;
    private final ConcurrentHashMap<UUID, CachedIds> cache = new ConcurrentHashMap<>();

    @Value("${services.social-service.url:}")
    private String socialServiceUrl;

    public UserBlockClient(
            RestTemplate loadBalancedRestTemplate,
            @Qualifier("directRestTemplate") RestTemplate directRestTemplate) {
        this.loadBalancedRestTemplate = loadBalancedRestTemplate;
        this.directRestTemplate = directRestTemplate;
    }

    public Set<UUID> getHiddenUserIds(UUID userUuid) {
        if (userUuid == null) {
            return Set.of();
        }

        CachedIds cached = cache.get(userUuid);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt() > now) {
            return cached.ids();
        }

        boolean useDirectUrl = socialServiceUrl != null && !socialServiceUrl.isBlank();
        String baseUrl = useDirectUrl
                ? socialServiceUrl.replaceAll("/+$", "")
                : "http://social-service";
        String url = baseUrl + "/friends/blocked/ids";
        RestTemplate client = useDirectUrl ? directRestTemplate : loadBalancedRestTemplate;

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", userUuid.toString());
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        try {
            ResponseEntity<List<UUID>> response = client.exchange(
                    url,
                    HttpMethod.GET,
                    entity,
                    new ParameterizedTypeReference<>() {
                    }
            );
            List<UUID> body = response.getBody();
            Set<UUID> ids = body != null ? Set.copyOf(new HashSet<>(body)) : Set.of();
            cache.put(userUuid, new CachedIds(ids, now + CACHE_TTL_MS));
            if (cache.size() > MAX_CACHE_ENTRIES) {
                cache.clear();
            }
            return ids;
        } catch (Exception e) {
            logger.warn("Unable to fetch blocked user IDs for {} from {}: {}",
                    userUuid, url, e.getMessage());
            return Set.of();
        }
    }
}
