package com.dayquest.apigateway.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.util.*;

public class AuthenticatedRequestWrapper extends HttpServletRequestWrapper {

    /** Identity headers are only ever set by the gateway, never accepted from clients. */
    static final String TRUSTED_HEADER_PREFIX = "x-user-";
    static final String TRUSTED_USERNAME_HEADER = "x-username";

    private final Map<String, String> customHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    public AuthenticatedRequestWrapper(HttpServletRequest request) {
        super(request);
        // Drop every client-supplied identity header (X-User-Id, X-User-Roles,
        // X-User-Premium, X-Username, ...). Downstream services trust these for
        // identity and rate limiting, so only values the gateway sets afterwards pass.
        Enumeration<String> names = request.getHeaderNames();
        if (names != null) {
            while (names.hasMoreElements()) {
                String name = names.nextElement();
                if (name == null) {
                    continue;
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith(TRUSTED_HEADER_PREFIX) || lower.equals(TRUSTED_USERNAME_HEADER)) {
                    customHeaders.put(name, null);
                }
            }
        }
        // Services rate-limit guests by X-Real-IP. Nginx sets it in production;
        // without it (local, or a misconfigured proxy) every guest would be keyed
        // on the gateway's own IP and share one bucket. Never overwrite Nginx's value.
        String realIp = request.getHeader(REAL_IP_HEADER);
        if ((realIp == null || realIp.isBlank()) && request.getRemoteAddr() != null) {
            customHeaders.put(REAL_IP_HEADER, request.getRemoteAddr());
        }
    }

    static final String REAL_IP_HEADER = "X-Real-IP";

    public void setHeader(String name, String value) {
        this.customHeaders.put(name, value);
    }

    @Override
    public String getHeader(String name) {
        if (customHeaders.containsKey(name)) {
            return customHeaders.get(name);
        }
        return super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if (customHeaders.containsKey(name)) {
            String value = customHeaders.get(name);
            if (value == null) {
                return Collections.emptyEnumeration();
            }
            return Collections.enumeration(Collections.singletonList(value));
        }
        return super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Enumeration<String> original = super.getHeaderNames();
        while (original.hasMoreElements()) {
            names.add(original.nextElement());
        }
        names.addAll(customHeaders.keySet());

        names.removeIf(name -> customHeaders.containsKey(name) && customHeaders.get(name) == null);

        return Collections.enumeration(names);
    }
}

