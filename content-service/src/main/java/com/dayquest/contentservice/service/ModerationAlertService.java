package com.dayquest.contentservice.service;

import com.dayquest.contentservice.model.Report;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Pings moderators about new reports through a chat webhook, so the 24 h
 * review promise doesn't depend on someone checking the dashboard.
 * Set DAYQUEST_MODERATION_WEBHOOK_URL to a Discord or Slack incoming webhook;
 * unset means alerts are off. Fire-and-forget: a failed ping never fails a report.
 */
@Service
public class ModerationAlertService {

    private static final Logger logger = LoggerFactory.getLogger(ModerationAlertService.class);

    private final String webhookUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Autowired
    public ModerationAlertService(@Value("${dayquest.moderation.webhook-url:}") String webhookUrl) {
        this(webhookUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    ModerationAlertService(String webhookUrl, HttpClient httpClient) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.httpClient = httpClient;
    }

    public boolean isEnabled() {
        return !webhookUrl.isEmpty();
    }

    static String describe(Report report, boolean autoHidden) {
        // No reporter identity or free text: the webhook lands in a third-party chat.
        String text = "New " + report.getType() + " report (" + report.getReason() + ") on "
                + report.getEntityId() + ". Review: admin dashboard > Reports.";
        return autoHidden ? text + " Auto-hidden: reported by several users." : text;
    }

    public void reportCreated(Report report, boolean autoHidden) {
        if (!isEnabled()) {
            return;
        }
        try {
            String text = describe(report, autoHidden);
            // "content" is Discord's field, "text" is Slack's; each ignores the other.
            String body = objectMapper.writeValueAsString(Map.of("content", text, "text", text));
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhookUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .thenAccept(response -> {
                        if (response.statusCode() >= 300) {
                            logger.warn("Moderation webhook answered {}", response.statusCode());
                        }
                    })
                    .exceptionally(e -> {
                        logger.warn("Moderation webhook failed: {}", e.getMessage());
                        return null;
                    });
        } catch (Exception e) {
            logger.warn("Could not send moderation alert: {}", e.getMessage());
        }
    }
}
