package com.dayquest.videoservice.service;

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
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads a friend group's quest of the day from quest-service, so an upload
 * can only be filed under the quest the group is actually playing today.
 * Fails closed with 503 when quest-service is unreachable.
 */
@Service
public class GroupQuestClient {

    /** Today's group quest as far as an upload needs it. */
    public record TodaysQuest(UUID questUuid, String title) {
    }

    private static final Logger logger = LoggerFactory.getLogger(GroupQuestClient.class);

    private final RestTemplate loadBalancedRestTemplate;
    private final RestTemplate directRestTemplate;

    @Value("${services.quest-service.url:}")
    private String questServiceUrl;

    public GroupQuestClient(
            RestTemplate loadBalancedRestTemplate,
            @Qualifier("directRestTemplate") RestTemplate directRestTemplate) {
        this.loadBalancedRestTemplate = loadBalancedRestTemplate;
        this.directRestTemplate = directRestTemplate;
    }

    /** Today's quest of the group, or empty when the pool is empty. */
    @SuppressWarnings("unchecked")
    public Optional<TodaysQuest> todaysQuest(UUID groupId, UUID userId) {
        boolean useDirectUrl = questServiceUrl != null && !questServiceUrl.isBlank();
        String baseUrl = useDirectUrl ? questServiceUrl.replaceAll("/+$", "") : "http://quest-service";
        String url = baseUrl + "/quests/groups/" + groupId + "/today";
        RestTemplate client = useDirectUrl ? directRestTemplate : loadBalancedRestTemplate;

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-User-Id", userId.toString());
        try {
            ResponseEntity<Map> response = client.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Map<String, Object> body = response.getBody();
            if (body == null || !(body.get("quest") instanceof Map<?, ?> quest)) {
                return Optional.empty();
            }
            Object uuid = quest.get("uuid");
            Object title = quest.get("title");
            return uuid == null
                    ? Optional.empty()
                    : Optional.of(new TodaysQuest(UUID.fromString(uuid.toString()), title != null ? title.toString() : null));
        } catch (Exception e) {
            logger.warn("Could not read today's quest of group {}: {}", groupId, e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Group quest check unavailable");
        }
    }
}
