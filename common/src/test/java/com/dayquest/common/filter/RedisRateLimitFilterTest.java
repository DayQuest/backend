package com.dayquest.common.filter;

import com.dayquest.common.config.RedisRateLimitConfig.RateLimitConfigurations;
import com.dayquest.common.config.RedisRateLimitConfig.RateLimitProperties;
import com.dayquest.common.config.RedisRateLimitConfig.RateLimitResult;
import com.dayquest.common.config.RedisRateLimitConfig.RedisRateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("RedisRateLimitFilter")
class RedisRateLimitFilterTest {

    private RedisRateLimitService service;
    private RateLimitConfigurations configurations;
    private RedisRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        service = mock(RedisRateLimitService.class);
        RateLimitResult allowed = new RateLimitResult(true, 5, 0);
        when(service.tryConsume(anyString(), anyInt(), any(Duration.class))).thenReturn(allowed);
        when(service.tryConsumeAnonymous(anyString())).thenReturn(allowed);
        when(service.tryConsumeAuthenticated(anyString())).thenReturn(allowed);
        when(service.tryConsumePremium(anyString())).thenReturn(allowed);
        configurations = new RateLimitConfigurations(new RateLimitProperties());
        filter = new RedisRateLimitFilter(service, configurations);
    }

    private void run(MockHttpServletRequest request) throws Exception {
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }

    @Test
    @DisplayName("Anonymous login is keyed on X-Real-IP, ignoring a client-sent X-Forwarded-For")
    void loginKeyedOnRealIpNotForwardedFor() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/login");
        request.addHeader("X-Forwarded-For", "6.6.6.6, 203.0.113.7");
        request.addHeader("X-Real-IP", "203.0.113.7");

        run(request);

        verify(service).tryConsume(eq("login:203.0.113.7"), eq(10), eq(Duration.ofMinutes(1)));
    }

    @Test
    @DisplayName("Without X-Real-IP the socket address is used, never X-Forwarded-For")
    void fallsBackToRemoteAddr() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/register");
        request.addHeader("X-Forwarded-For", "6.6.6.6");
        request.setRemoteAddr("10.0.0.5");

        run(request);

        verify(service).tryConsume(eq("register:10.0.0.5"), eq(5), eq(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("Upload limit applies to POST /videos/upload with the daily cap")
    void uploadLimitAppliesToUploadRoute() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/videos/upload");
        request.addHeader("X-User-Id", "user-1");
        request.addHeader("Authorization", "Bearer x");

        run(request);

        verify(service).tryConsume(eq("upload:user-1"), eq(10), eq(Duration.ofDays(1)));
    }

    @Test
    @DisplayName("Votes and views do not consume the upload budget")
    void votesAndViewsAreNotUploads() throws Exception {
        for (String path : new String[] {"/videos/abc/vote", "/videos/abc/view", "/videos/next"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            request.addHeader("X-User-Id", "user-1");
            request.addHeader("Authorization", "Bearer x");
            run(request);
        }

        verify(service, never()).tryConsume(eq("upload:user-1"), anyInt(), any(Duration.class));
    }

    @Test
    @DisplayName("Email-sending endpoints share a per-IP hourly budget")
    void emailEndpointsAreLimited() throws Exception {
        for (String path : new String[] {"/auth/resend-verification", "/auth/forgot-password", "/auth/2fa/resend"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            request.addHeader("X-Real-IP", "198.51.100.9");
            run(request);
        }

        verify(service, org.mockito.Mockito.times(3))
                .tryConsume(eq("email:198.51.100.9"), eq(5), eq(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("Endpoint limits can be overridden through properties")
    void endpointLimitsAreConfigurable() {
        RateLimitProperties properties = new RateLimitProperties();
        RateLimitProperties.EndpointLimit relaxed = new RateLimitProperties.EndpointLimit();
        relaxed.setCapacity(1000);
        relaxed.setWindow(Duration.ofMinutes(1));
        properties.getEndpoints().put("login", relaxed);

        RateLimitConfigurations configured = new RateLimitConfigurations(properties);

        assertEquals(1000, configured.getLoginLimit());
        assertEquals(5, configured.getRegisterLimit());
        assertEquals(Duration.ofHours(1), configured.getRegisterWindow());
    }

    @Test
    @DisplayName("With trust-user-id-header=false (gateway) a client-sent X-User-Id cannot pick the bucket")
    void untrustedUserIdHeaderIsIgnored() throws Exception {
        RateLimitProperties props = new RateLimitProperties();
        props.setTrustUserIdHeader(false);
        RedisRateLimitFilter gatewayFilter = new RedisRateLimitFilter(service, new RateLimitConfigurations(props));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/login");
        request.addHeader("X-User-Id", "spoofed-1");
        request.setRemoteAddr("10.0.0.9");

        gatewayFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(service).tryConsume(eq("login:10.0.0.9"), eq(10), eq(Duration.ofMinutes(1)));
    }
}
