package com.dayquest.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@DisplayName("GlobalExceptionHandler")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("GET", "/x"));

    @Test
    @DisplayName("Unexpected errors return a generic message, never internal hosts or exception text")
    void genericErrorHidesInternals() {
        Exception ex = new RuntimeException(
                "I/O error on GET request for \"http://192.168.107.14:8081/auth/terms/current\": Connection refused");

        ResponseEntity<Map<String, Object>> response = handler.handleGenericException(ex, request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        String message = String.valueOf(response.getBody().get("message"));
        assertFalse(message.contains("192.168"), message);
        assertFalse(message.contains("Connection refused"), message);
    }

    @Test
    @DisplayName("Unknown routes return 404, not 500")
    void unknownRouteIs404() {
        NoResourceFoundException ex = new NoResourceFoundException(HttpMethod.GET, "legals/terms/current");

        ResponseEntity<Map<String, Object>> response = handler.handleNoResourceFound(ex, request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
