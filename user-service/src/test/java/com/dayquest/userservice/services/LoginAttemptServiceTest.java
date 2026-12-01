package com.dayquest.userservice.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("LoginAttemptService Unit Tests")
class LoginAttemptServiceTest {

    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        service = new LoginAttemptService();
        service.configure(5, 300);
    }

    @Test
    @DisplayName("Locks account after reaching max failed attempts and clears on success")
    void locksAndClears() {
        for (int i = 0; i < 4; i++) {
            service.recordFailedAttempt("Alice");
            assertEquals(0L, service.getLockoutRemainingSeconds("alice"));
        }

        service.recordFailedAttempt("ALICE");
        long remaining = service.getLockoutRemainingSeconds("alice");
        assertTrue(remaining > 0 && remaining <= 300);

        service.clearFailures("Alice");
        assertEquals(0L, service.getLockoutRemainingSeconds("alice"));
    }

    @Test
    @DisplayName("Disables lockout when maxAttempts is 0")
    void disabledWhenMaxAttemptsZero() {
        service.configure(0, 300);
        for (int i = 0; i < 10; i++) {
            service.recordFailedAttempt("alice");
        }
        assertEquals(0L, service.getLockoutRemainingSeconds("alice"));
    }
}
