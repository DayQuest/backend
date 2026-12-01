package com.dayquest.apigateway.config;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("AuthenticatedRequestWrapper Tests")
class AuthenticatedRequestWrapperTest {

    @Test
    @DisplayName("Forwards the client address as X-Real-IP when no proxy set one")
    void setsRealIpFromRemoteAddressWhenMissing() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.setRemoteAddr("203.0.113.7");

        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        assertEquals("203.0.113.7", wrapper.getHeader("X-Real-IP"));
        assertTrue(Collections.list(wrapper.getHeaderNames()).contains("X-Real-IP"));
    }

    @Test
    @DisplayName("Keeps X-Real-IP set by Nginx")
    void keepsRealIpFromProxy() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.setRemoteAddr("172.18.0.5");
        originalRequest.addHeader("X-Real-IP", "198.51.100.23");

        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        assertEquals("198.51.100.23", wrapper.getHeader("X-Real-IP"));
    }

    @Test
    @DisplayName("Should add custom header")
    void shouldAddCustomHeader() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        wrapper.setHeader("X-User-Id", "12345");

        assertEquals("12345", wrapper.getHeader("X-User-Id"));
    }

    @Test
    @DisplayName("Should return original header if custom not set")
    void shouldReturnOriginalHeaderIfCustomNotSet() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.addHeader("Authorization", "Bearer token");
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        assertEquals("Bearer token", wrapper.getHeader("Authorization"));
    }

    @Test
    @DisplayName("Should override original header with custom")
    void shouldOverrideOriginalHeaderWithCustom() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.addHeader("X-Custom", "original");
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        wrapper.setHeader("X-Custom", "custom");

        assertEquals("custom", wrapper.getHeader("X-Custom"));
    }

    @Test
    @DisplayName("Should include custom headers in header names")
    void shouldIncludeCustomHeadersInHeaderNames() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.addHeader("Original-Header", "value");
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        wrapper.setHeader("Custom-Header", "value");

        List<String> headerNames = Collections.list(wrapper.getHeaderNames());
        assertTrue(headerNames.contains("Custom-Header"));
        assertTrue(headerNames.contains("Original-Header"));
    }

    @Test
    @DisplayName("Should drop every client-supplied X-User-* header")
    void shouldDropClientSuppliedIdentityHeaders() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.addHeader("X-User-Id", "forged-id");
        originalRequest.addHeader("X-User-Id", "second-forged-id");
        originalRequest.addHeader("x-user-roles", "ROLE_ADMIN");
        originalRequest.addHeader("X-User-Premium", "true");
        originalRequest.addHeader("X-Username", "forged-name");
        originalRequest.addHeader("X-Request-Id", "kept");
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        assertNull(wrapper.getHeader("X-Username"));
        assertEquals("kept", wrapper.getHeader("X-Request-Id"));
        assertNull(wrapper.getHeader("X-User-Id"));
        assertFalse(wrapper.getHeaders("X-User-Id").hasMoreElements());
        assertNull(wrapper.getHeader("X-User-Roles"));
        assertNull(wrapper.getHeader("X-User-Premium"));
        List<String> names = Collections.list(wrapper.getHeaderNames());
        assertTrue(names.stream().noneMatch(n -> n.toLowerCase().startsWith("x-user-")));
    }

    @Test
    @DisplayName("Gateway-set identity header replaces a forged one")
    void gatewaySetHeaderReplacesForgedOne() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        originalRequest.addHeader("X-User-Roles", "ROLE_ADMIN");
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        wrapper.setHeader("X-User-Roles", "ROLE_USER");

        assertEquals("ROLE_USER", wrapper.getHeader("X-User-Roles"));
        assertEquals(List.of("ROLE_USER"), Collections.list(wrapper.getHeaders("X-User-Roles")));
    }

    @Test
    @DisplayName("Should return custom header values")
    void shouldReturnCustomHeaderValues() {
        MockHttpServletRequest originalRequest = new MockHttpServletRequest();
        AuthenticatedRequestWrapper wrapper = new AuthenticatedRequestWrapper(originalRequest);

        wrapper.setHeader("X-Roles", "ROLE_USER,ROLE_ADMIN");

        List<String> values = Collections.list(wrapper.getHeaders("X-Roles"));
        assertEquals(1, values.size());
        assertEquals("ROLE_USER,ROLE_ADMIN", values.get(0));
    }
}

