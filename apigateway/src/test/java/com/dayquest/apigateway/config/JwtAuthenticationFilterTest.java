package com.dayquest.apigateway.config;

import com.dayquest.apigateway.services.GatewayJwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("JwtAuthenticationFilter Tests")
class JwtAuthenticationFilterTest {

    private GatewayJwtService jwtService;
    private SecurityProperties securityProperties;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtService = new GatewayJwtService();
        String base64Secret = Base64.getEncoder().encodeToString(
                "dayquest-super-secret-jwt-key-for-testing-purposes-12345".getBytes());
        ReflectionTestUtils.setField(jwtService, "secretKey", base64Secret);
        ReflectionTestUtils.setField(jwtService, "accessTokenExpiration", 900000L);
        ReflectionTestUtils.setField(jwtService, "refreshTokenExpiration", 604800000L);

        securityProperties = new SecurityProperties();
        securityProperties.setIncludeDevPublicPaths(false);
        securityProperties.init();

        filter = new JwtAuthenticationFilter(jwtService, securityProperties);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should allow guest GET /videos without token and strip spoofed headers")
    void shouldAllowGuestGetVideosAndStripSpoofedHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/videos");
        request.addHeader("X-User-Id", UUID.randomUUID().toString());
        request.addHeader("X-User-Roles", "ROLE_ADMIN");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(argThat(req -> {
            HttpServletRequest httpReq = (HttpServletRequest) req;
            return httpReq.getHeader("X-User-Id") == null
                    && httpReq.getHeader("X-User-Roles") == null;
        }), eq(response));
    }

    @Test
    @DisplayName("Should inject X-User headers on optional-auth GET when valid token is provided")
    void shouldInjectUserHeadersOnOptionalAuthGetWithValidToken() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateAccessToken(userId, "alice", List.of("ROLE_USER"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/quests/top");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(argThat(req -> {
            HttpServletRequest httpReq = (HttpServletRequest) req;
            return userId.toString().equals(httpReq.getHeader("X-User-Id"))
                    && "alice".equals(httpReq.getHeader("X-Username"))
                    && "ROLE_USER".equals(httpReq.getHeader("X-User-Roles"));
        }), eq(response));
    }

    @Test
    @DisplayName("Should reject optional-auth GET with 401 when invalid Bearer token is sent")
    void shouldReturn401OnOptionalAuthGetWithInvalidToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/videos");
        request.addHeader("Authorization", "Bearer invalid.jwt.token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("Should require authentication for GET /videos/following and GET /quests/daily")
    void shouldRequireAuthForExcludedUserSpecificGets() throws Exception {
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest followingReq = new MockHttpServletRequest("GET", "/videos/following");
        MockHttpServletResponse followingRes = new MockHttpServletResponse();
        filter.doFilter(followingReq, followingRes, chain);
        assertEquals(401, followingRes.getStatus());

        MockHttpServletRequest dailyReq = new MockHttpServletRequest("GET", "/quests/daily");
        MockHttpServletResponse dailyRes = new MockHttpServletResponse();
        filter.doFilter(dailyReq, dailyRes, chain);
        assertEquals(401, dailyRes.getStatus());

        MockHttpServletRequest mineReq = new MockHttpServletRequest("GET", "/videos/mine");
        MockHttpServletResponse mineRes = new MockHttpServletResponse();
        filter.doFilter(mineReq, mineRes, chain);
        assertEquals(401, mineRes.getStatus());

        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("Should require authentication for mutating requests on guest-readable paths")
    void shouldRequireAuthForPostVideosUpload() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/videos/upload");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("Should allow public /legals/** and /auth/beta/is-valid without token")
    void shouldAllowPublicEndpointsWithoutToken() throws Exception {
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest legalReq = new MockHttpServletRequest("GET", "/legals/agb");
        MockHttpServletResponse legalRes = new MockHttpServletResponse();
        filter.doFilter(legalReq, legalRes, chain);
        assertEquals(200, legalRes.getStatus());

        MockHttpServletRequest betaReq = new MockHttpServletRequest("POST", "/auth/beta/is-valid");
        MockHttpServletResponse betaRes = new MockHttpServletResponse();
        filter.doFilter(betaReq, betaRes, chain);
        assertEquals(200, betaRes.getStatus());

        verify(chain, times(2)).doFilter(any(), any());
    }
}
