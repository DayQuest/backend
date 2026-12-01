package com.dayquest.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Enterprise Redis-based Rate Limiting configuration.
 * Uses Redis sliding window algorithm for distributed rate limiting.
 *
 * Enable by setting: spring.data.redis.enabled=true
 */
@Configuration
@ConditionalOnProperty(name = "spring.data.redis.enabled", havingValue = "true", matchIfMissing = false)
@EnableConfigurationProperties(RedisRateLimitConfig.RateLimitProperties.class)
public class RedisRateLimitConfig {

    /**
     * Rate limit service for distributed rate limiting using Redis.
     */
    @Bean
    public RedisRateLimitService redisRateLimitService(StringRedisTemplate redisTemplate,
                                                         RateLimitProperties properties,
                                                         @Value("${spring.application.name:app}") String namespace) {
        return new RedisRateLimitService(redisTemplate, properties, namespace);
    }

    /**
     * Rate limit configurations for different API endpoints.
     */
    @Bean
    public RateLimitConfigurations rateLimitConfigurations(RateLimitProperties properties) {
        return new RateLimitConfigurations(properties);
    }

    /**
     * Rate limit properties configurable via application.yml.
     */
    @ConfigurationProperties(prefix = "rate-limit")
    public static class RateLimitProperties {
        private Map<String, EndpointLimit> endpoints = new HashMap<>();
        private DefaultLimits defaults = new DefaultLimits();
        /**
         * Key buckets on X-User-Id. True behind the gateway, which sets that header from
         * the JWT. The gateway itself sets this false: its limiter runs before the JWT is
         * checked, so the header there is whatever the client sent.
         */
        private boolean trustUserIdHeader = true;

        public boolean isTrustUserIdHeader() { return trustUserIdHeader; }
        public void setTrustUserIdHeader(boolean trustUserIdHeader) { this.trustUserIdHeader = trustUserIdHeader; }

        public static class EndpointLimit {
            private int capacity = 100;
            private Duration window = Duration.ofMinutes(1);

            public int getCapacity() { return capacity; }
            public void setCapacity(int capacity) { this.capacity = capacity; }
            public Duration getWindow() { return window; }
            public void setWindow(Duration window) { this.window = window; }
        }

        public static class DefaultLimits {
            private int anonymousCapacity = 100;
            private Duration anonymousWindow = Duration.ofMinutes(1);
            private int authenticatedCapacity = 500;
            private Duration authenticatedWindow = Duration.ofMinutes(1);
            private int premiumCapacity = 2000;
            private Duration premiumWindow = Duration.ofMinutes(1);

            // Getters and setters
            public int getAnonymousCapacity() { return anonymousCapacity; }
            public void setAnonymousCapacity(int anonymousCapacity) { this.anonymousCapacity = anonymousCapacity; }
            public Duration getAnonymousWindow() { return anonymousWindow; }
            public void setAnonymousWindow(Duration anonymousWindow) { this.anonymousWindow = anonymousWindow; }
            public int getAuthenticatedCapacity() { return authenticatedCapacity; }
            public void setAuthenticatedCapacity(int authenticatedCapacity) { this.authenticatedCapacity = authenticatedCapacity; }
            public Duration getAuthenticatedWindow() { return authenticatedWindow; }
            public void setAuthenticatedWindow(Duration authenticatedWindow) { this.authenticatedWindow = authenticatedWindow; }
            public int getPremiumCapacity() { return premiumCapacity; }
            public void setPremiumCapacity(int premiumCapacity) { this.premiumCapacity = premiumCapacity; }
            public Duration getPremiumWindow() { return premiumWindow; }
            public void setPremiumWindow(Duration premiumWindow) { this.premiumWindow = premiumWindow; }
        }

        public Map<String, EndpointLimit> getEndpoints() { return endpoints; }
        public void setEndpoints(Map<String, EndpointLimit> endpoints) { this.endpoints = endpoints; }
        public DefaultLimits getDefaults() { return defaults; }
        public void setDefaults(DefaultLimits defaults) { this.defaults = defaults; }
    }

    /**
     * Redis-based rate limiting service using sliding window algorithm.
     */
    public static class RedisRateLimitService {
        private final StringRedisTemplate redisTemplate;
        private final RateLimitProperties properties;
        // The gateway and the service behind it both run this limiter against one Redis.
        // Without a per-service namespace a single request was counted twice in the same
        // bucket, halving every limit (5 registrations/hour became 2).
        private final String namespace;

        public RedisRateLimitService(StringRedisTemplate redisTemplate, RateLimitProperties properties,
                                     String namespace) {
            this.redisTemplate = redisTemplate;
            this.properties = properties;
            this.namespace = namespace;
        }

        /**
         * Check if request is allowed and consume a token.
         * Returns remaining tokens or -1 if rate limited.
         */
        public RateLimitResult tryConsume(String key, int limit, Duration window) {
            String redisKey = "ratelimit:" + namespace + ":" + key;
            long now = System.currentTimeMillis();
            long windowStart = now - window.toMillis();

            org.springframework.data.redis.core.ZSetOperations<String, String> zSetOps = redisTemplate.opsForZSet();

            // Remove old entries
            zSetOps.removeRangeByScore(redisKey, 0, windowStart);

            // Count current requests
            Long count = zSetOps.zCard(redisKey);
            long actualCount = (count != null) ? count : 0L;

            if (actualCount < limit) {
                // Add current request
                zSetOps.add(redisKey, String.valueOf(now), now);
                redisTemplate.expire(redisKey, window);
                return new RateLimitResult(true, limit - (int) actualCount - 1, 0);
            } else {
                // Rate limited - calculate wait time
                java.util.Set<String> oldestSet = zSetOps.range(redisKey, 0, 0);
                long waitTime = window.getSeconds();
                if (oldestSet != null && !oldestSet.isEmpty()) {
                    String oldestElement = oldestSet.iterator().next();
                    if (oldestElement != null) {
                        Double score = zSetOps.score(redisKey, oldestElement);
                        if (score != null) {
                            waitTime = (long) (score.doubleValue() + window.toMillis() - now) / 1000;
                        }
                    }
                }
                return new RateLimitResult(false, 0, waitTime);
            }
        }

        /**
         * Get rate limit for anonymous users.
         */
        public RateLimitResult tryConsumeAnonymous(String key) {
            return tryConsume("anon:" + key,
                    properties.getDefaults().getAnonymousCapacity(),
                    properties.getDefaults().getAnonymousWindow());
        }

        /**
         * Get rate limit for authenticated users.
         */
        public RateLimitResult tryConsumeAuthenticated(String userId) {
            return tryConsume("auth:" + userId,
                    properties.getDefaults().getAuthenticatedCapacity(),
                    properties.getDefaults().getAuthenticatedWindow());
        }

        /**
         * Get rate limit for premium users.
         */
        public RateLimitResult tryConsumePremium(String userId) {
            return tryConsume("premium:" + userId,
                    properties.getDefaults().getPremiumCapacity(),
                    properties.getDefaults().getPremiumWindow());
        }

        /**
         * Get rate limit for specific endpoint.
         */
        public RateLimitResult tryConsumeEndpoint(String key, String endpoint) {
            RateLimitProperties.EndpointLimit limit = properties.getEndpoints().get(endpoint);
            if (limit != null) {
                return tryConsume("endpoint:" + endpoint + ":" + key, limit.getCapacity(), limit.getWindow());
            }
            return tryConsumeAuthenticated(key);
        }
    }

    /**
     * Result of rate limit check.
     */
    public static class RateLimitResult {
        private final boolean allowed;
        private final int remainingTokens;
        private final long retryAfterSeconds;

        public RateLimitResult(boolean allowed, int remainingTokens, long retryAfterSeconds) {
            this.allowed = allowed;
            this.remainingTokens = remainingTokens;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public boolean isAllowed() { return allowed; }
        public int getRemainingTokens() { return remainingTokens; }
        public long getRetryAfterSeconds() { return retryAfterSeconds; }
    }

    /**
     * Holds rate limit configurations for different scenarios.
     */
    public static class RateLimitConfigurations {
        private final RateLimitProperties properties;

        public RateLimitConfigurations(RateLimitProperties properties) {
            this.properties = properties;
        }

        public RateLimitProperties.DefaultLimits getDefaults() {
            return properties.getDefaults();
        }

        public boolean isTrustUserIdHeader() {
            return properties.isTrustUserIdHeader();
        }

        public RateLimitProperties.EndpointLimit getEndpointLimit(String endpoint) {
            return properties.getEndpoints().get(endpoint);
        }

        // Critical-endpoint limits. Defaults are production-safe for an open beta;
        // override per environment with rate-limit.endpoints.<name>.capacity/window
        // (env: RATE_LIMIT_ENDPOINTS_<NAME>_CAPACITY / _WINDOW), e.g. relaxed values
        // for the local E2E smoke test, which logs in many times from one IP.
        static final String LOGIN = "login";
        static final String REGISTER = "register";
        static final String UPLOAD = "upload";
        static final String SEARCH = "search";
        static final String EMAIL = "email";

        private RateLimitProperties.EndpointLimit endpoint(String name, int capacity, Duration window) {
            RateLimitProperties.EndpointLimit configured = properties.getEndpoints().get(name);
            if (configured != null) {
                return configured;
            }
            RateLimitProperties.EndpointLimit fallback = new RateLimitProperties.EndpointLimit();
            fallback.setCapacity(capacity);
            fallback.setWindow(window);
            return fallback;
        }

        /** 10 login attempts per minute per IP. */
        public int getLoginLimit() { return endpoint(LOGIN, 10, Duration.ofMinutes(1)).getCapacity(); }
        public Duration getLoginWindow() { return endpoint(LOGIN, 10, Duration.ofMinutes(1)).getWindow(); }

        /** 5 registrations per hour per IP. */
        public int getRegisterLimit() { return endpoint(REGISTER, 5, Duration.ofHours(1)).getCapacity(); }
        public Duration getRegisterWindow() { return endpoint(REGISTER, 5, Duration.ofHours(1)).getWindow(); }

        /** 5 email-sending requests (resend verification, forgot password, 2FA codes) per hour per IP. */
        public int getEmailLimit() { return endpoint(EMAIL, 5, Duration.ofHours(1)).getCapacity(); }
        public Duration getEmailWindow() { return endpoint(EMAIL, 5, Duration.ofHours(1)).getWindow(); }

        /** 10 video uploads per day per user (doubles as the daily upload cap). */
        public int getVideoUploadLimit() { return endpoint(UPLOAD, 10, Duration.ofDays(1)).getCapacity(); }
        public Duration getVideoUploadWindow() { return endpoint(UPLOAD, 10, Duration.ofDays(1)).getWindow(); }

        /** 60 searches per minute per user/IP. */
        public int getSearchLimit() { return endpoint(SEARCH, 60, Duration.ofMinutes(1)).getCapacity(); }
        public Duration getSearchWindow() { return endpoint(SEARCH, 60, Duration.ofMinutes(1)).getWindow(); }
    }
}

