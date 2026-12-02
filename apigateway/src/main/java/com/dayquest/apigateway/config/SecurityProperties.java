package com.dayquest.apigateway.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "security")
public class SecurityProperties {

    private List<String> publicPaths = new ArrayList<>();

    private List<String> optionalAuthGetPaths = new ArrayList<>();

    private List<String> protectedGetExclusions = new ArrayList<>(Arrays.asList(
            "/videos/following",
            "/videos/mine",
            "/quests/daily",
            "/quests/daily/**",
            // Group content is members-only; never let a guest GET fall through.
            "/quests/groups/**",
            "/videos/groups/**"
    ));

    private boolean includeDevPublicPaths = true;

    private List<String> corsAllowedOriginPatterns = new ArrayList<>(Arrays.asList(
            "https://dayquest.de",
            "https://*.dayquest.de",
            "https://www.dayquest.de",
            "https://app.dayquest.de",
            "http://localhost:*",
            "http://127.0.0.1:*"
    ));

    private static final List<String> CORE_PUBLIC_PATHS = Arrays.asList(
            // Authentication endpoints
            "/auth/login",
            "/auth/register",
            "/auth/refresh",
            "/auth/verify",
            "/auth/resend-verification",
            "/auth/forgot-password",
            "/auth/reset-password",
            "/auth/beta/is-valid",
            "/auth/terms/current",
            "/auth/2fa/verify",
            "/auth/2fa/resend",
            // Public resources
            "/users/profilepicture/**",
            "/legals/**",
            // Health probes
            "/actuator/health",
            "/actuator/health/**"
    );

    private static final List<String> DEFAULT_OPTIONAL_AUTH_GET_PATHS = Arrays.asList(
            "/videos",
            "/videos/*",
            "/videos/user/*",
            "/comments/video/**",
            "/comments/quest/**",
            "/comments/count/**",
            "/users/profile/**",
            "/users/*/badges",
            "/quests",
            "/quests/*",
            "/quests/top",
            "/quests/random",
            "/quests/user/**",
            "/badges",
            "/badges/**",
            "/streaks/leaderboard",
            "/streaks/leaderboard/**"
    );

    private static final List<String> DEV_PUBLIC_PATHS = Arrays.asList(
            // Gateway info & full actuator (dev only)
            "/gateway/**",
            "/actuator/**",
            // Swagger/OpenAPI
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/v3/api-docs.yaml",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/swagger-ui/index.html",
            "/webjars/**",
            "/swagger-resources/**",
            "/swagger-config",
            "/api-docs/**",
            "/redoc",
            // Service API docs
            "/user-service/v3/api-docs",
            "/quest-service/v3/api-docs",
            "/notification-service/v3/api-docs",
            "/video-service/v3/api-docs",
            "/social-service/v3/api-docs",
            "/content-service/v3/api-docs"
    );

    @PostConstruct
    public void init() {
        for (String defaultPath : CORE_PUBLIC_PATHS) {
            if (!publicPaths.contains(defaultPath)) {
                publicPaths.add(defaultPath);
            }
        }
        for (String optionalGetPath : DEFAULT_OPTIONAL_AUTH_GET_PATHS) {
            if (!optionalAuthGetPaths.contains(optionalGetPath)) {
                optionalAuthGetPaths.add(optionalGetPath);
            }
        }
        if (includeDevPublicPaths) {
            for (String devPath : DEV_PUBLIC_PATHS) {
                if (!publicPaths.contains(devPath)) {
                    publicPaths.add(devPath);
                }
            }
        }
    }

    public List<String> getPublicPaths() {
        return publicPaths;
    }

    public void setPublicPaths(List<String> publicPaths) {
        this.publicPaths = new ArrayList<>(publicPaths);
    }

    public List<String> getOptionalAuthGetPaths() {
        return optionalAuthGetPaths;
    }

    public void setOptionalAuthGetPaths(List<String> optionalAuthGetPaths) {
        this.optionalAuthGetPaths = new ArrayList<>(optionalAuthGetPaths);
    }

    public List<String> getProtectedGetExclusions() {
        return protectedGetExclusions;
    }

    public void setProtectedGetExclusions(List<String> protectedGetExclusions) {
        this.protectedGetExclusions = new ArrayList<>(protectedGetExclusions);
    }

    public boolean isIncludeDevPublicPaths() {
        return includeDevPublicPaths;
    }

    public void setIncludeDevPublicPaths(boolean includeDevPublicPaths) {
        this.includeDevPublicPaths = includeDevPublicPaths;
    }

    public List<String> getCorsAllowedOriginPatterns() {
        return corsAllowedOriginPatterns;
    }

    public void setCorsAllowedOriginPatterns(List<String> corsAllowedOriginPatterns) {
        this.corsAllowedOriginPatterns = new ArrayList<>(corsAllowedOriginPatterns);
    }
}
