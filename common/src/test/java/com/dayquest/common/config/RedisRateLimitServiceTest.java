package com.dayquest.common.config;

import com.dayquest.common.config.RedisRateLimitConfig.RateLimitProperties;
import com.dayquest.common.config.RedisRateLimitConfig.RedisRateLimitService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("RedisRateLimitService")
class RedisRateLimitServiceTest {

    @Test
    @DisplayName("Keys are namespaced per service so the gateway and the service behind it never count one request twice")
    @SuppressWarnings("unchecked")
    void keysAreNamespacedPerService() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ZSetOperations<String, String> zset = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(zset.zCard(anyString())).thenReturn(0L);

        RedisRateLimitService gateway = new RedisRateLimitService(redis, new RateLimitProperties(), "api-gateway");
        RedisRateLimitService userService = new RedisRateLimitService(redis, new RateLimitProperties(), "user-service");

        gateway.tryConsume("register:10.0.0.5", 5, Duration.ofHours(1));
        userService.tryConsume("register:10.0.0.5", 5, Duration.ofHours(1));

        verify(zset).add(eq("ratelimit:api-gateway:register:10.0.0.5"), anyString(), anyDouble());
        verify(zset).add(eq("ratelimit:user-service:register:10.0.0.5"), anyString(), anyDouble());
    }
}
