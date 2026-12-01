package com.dayquest.apigateway.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("SecurityProperties Tests")
class SecurityPropertiesTest {

    @Test
    @DisplayName("Should have default public paths after init")
    void shouldHaveDefaultPublicPaths() {
        SecurityProperties properties = new SecurityProperties();
        // Simulate Spring's @PostConstruct behavior
        properties.init();

        List<String> publicPaths = properties.getPublicPaths();

        assertNotNull(publicPaths);
        assertTrue(publicPaths.contains("/auth/login"));
        assertTrue(publicPaths.contains("/auth/register"));
        assertTrue(publicPaths.contains("/auth/refresh"));
        assertTrue(publicPaths.contains("/auth/verify"));
        assertTrue(publicPaths.contains("/auth/forgot-password"));
        assertTrue(publicPaths.contains("/auth/reset-password"));
        assertTrue(publicPaths.contains("/actuator/**"));
    }

    @Test
    @DisplayName("Should allow setting custom public paths")
    void shouldAllowSettingCustomPublicPaths() {
        SecurityProperties properties = new SecurityProperties();
        List<String> customPaths = List.of("/custom/path", "/another/path");

        properties.setPublicPaths(customPaths);

        assertEquals(customPaths, properties.getPublicPaths());
    }

    @Test
    @DisplayName("Should exclude dev and Swagger paths when includeDevPublicPaths is false")
    void shouldExcludeDevAndSwaggerPathsWhenDisabled() {
        SecurityProperties properties = new SecurityProperties();
        properties.setIncludeDevPublicPaths(false);
        properties.init();

        List<String> publicPaths = properties.getPublicPaths();

        assertTrue(publicPaths.contains("/auth/login"));
        assertTrue(publicPaths.contains("/auth/register"));
        assertTrue(publicPaths.contains("/auth/beta/is-valid"));
        assertTrue(publicPaths.contains("/auth/2fa/verify"));
        assertTrue(publicPaths.contains("/auth/2fa/resend"));
        assertTrue(publicPaths.contains("/legals/**"));
        assertTrue(publicPaths.contains("/actuator/health"));
        assertFalse(publicPaths.contains("/swagger-ui/**"));
        assertFalse(publicPaths.contains("/redoc"));
        assertFalse(publicPaths.contains("/actuator/**"));
    }

    @Test
    @DisplayName("Prod configuration excludes Swagger, Gateway, and full Actuator while keeping core public paths")
    void shouldEnforceProdExclusionsWhenPublicPathsReset() {
        SecurityProperties properties = new SecurityProperties();
        properties.setIncludeDevPublicPaths(false);
        properties.setPublicPaths(List.of());
        properties.init();

        List<String> publicPaths = properties.getPublicPaths();

        assertFalse(publicPaths.contains("/swagger-ui/**"));
        assertFalse(publicPaths.contains("/v3/api-docs/**"));
        assertFalse(publicPaths.contains("/gateway/**"));
        assertFalse(publicPaths.contains("/actuator/**"));

        assertTrue(publicPaths.contains("/actuator/health"));
        assertTrue(publicPaths.contains("/auth/beta/is-valid"));
        assertTrue(publicPaths.contains("/auth/2fa/verify"));
        assertTrue(publicPaths.contains("/legals/**"));
    }

    @Test
    @DisplayName("Should populate optional-auth GET paths and protected exclusions")
    void shouldPopulateOptionalAuthGetPathsAndProtectedExclusions() {
        SecurityProperties properties = new SecurityProperties();
        properties.init();

        assertTrue(properties.getOptionalAuthGetPaths().contains("/videos"));
        assertTrue(properties.getOptionalAuthGetPaths().contains("/videos/*"));
        assertTrue(properties.getOptionalAuthGetPaths().contains("/quests/top"));
        assertTrue(properties.getOptionalAuthGetPaths().contains("/users/profile/**"));
        assertTrue(properties.getProtectedGetExclusions().contains("/videos/following"));
        assertTrue(properties.getProtectedGetExclusions().contains("/videos/mine"));
        assertTrue(properties.getProtectedGetExclusions().contains("/quests/daily"));
    }

    @Test
    @DisplayName("Prod properties externalizes CORS_ALLOWED_ORIGINS with secure defaults")
    void shouldExternalizeCorsAllowedOriginsInProdProperties() throws IOException {
        Properties prodProps = new Properties();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("application-prod.properties")) {
            assertNotNull(is, "application-prod.properties must exist on classpath");
            prodProps.load(is);
        }

        assertEquals("false", prodProps.getProperty("security.include-dev-public-paths"));
        String corsProp = prodProps.getProperty("security.cors-allowed-origin-patterns");
        assertNotNull(corsProp);
        assertTrue(corsProp.startsWith("${CORS_ALLOWED_ORIGINS:"));
        assertTrue(corsProp.contains("https://app.dayquest.de"));
        assertTrue(corsProp.contains("https://admin.dayquest.de"));
    }
}

