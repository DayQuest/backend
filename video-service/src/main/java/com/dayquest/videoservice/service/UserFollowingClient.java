package com.dayquest.videoservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class UserFollowingClient {

    private static final Logger logger = LoggerFactory.getLogger(UserFollowingClient.class);

    private final RestTemplate loadBalancedRestTemplate;
    private final RestTemplate directRestTemplate;

    @Value("${services.user-service.url:}")
    private String userServiceUrl;

    public UserFollowingClient(
            RestTemplate loadBalancedRestTemplate,
            @Qualifier("directRestTemplate") RestTemplate directRestTemplate) {
        this.loadBalancedRestTemplate = loadBalancedRestTemplate;
        this.directRestTemplate = directRestTemplate;
    }

    public List<UUID> getFollowedUserIds(UUID userUuid) {
        if (userUuid == null) {
            return List.of();
        }

        boolean useDirectUrl = userServiceUrl != null && !userServiceUrl.isBlank();
        String baseUrl = useDirectUrl
                ? userServiceUrl.replaceAll("/+$", "")
                : "http://user-service";
        String url = baseUrl + "/users/" + userUuid + "/following/ids";
        RestTemplate client = useDirectUrl ? directRestTemplate : loadBalancedRestTemplate;

        try {
            ResponseEntity<List<UUID>> response = client.exchange(
                    url,
                    HttpMethod.GET,
                    null,
                    new ParameterizedTypeReference<>() {
                    }
            );
            List<UUID> body = response.getBody();
            return body != null ? body : List.of();
        } catch (HttpClientErrorException.NotFound e) {
            return List.of();
        } catch (Exception e) {
            logger.error("Failed to fetch followed user IDs for {} from {}: {}", userUuid, url, e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Unable to fetch followed users");
        }
    }
}
