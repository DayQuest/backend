package com.dayquest.userservice.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LoginAttemptService {

    private static final int MAX_TRACKED_ACCOUNTS = 20_000;

    private static final class AttemptState {
        int failures;
        Instant lockedUntil;
        Instant updatedAt;

        AttemptState() {
            this.updatedAt = Instant.now();
        }
    }

    private final ConcurrentHashMap<String, AttemptState> attempts = new ConcurrentHashMap<>();

    @Value("${dayquest.auth.lockout.max-attempts:5}")
    private int maxAttempts = 5;

    @Value("${dayquest.auth.lockout.duration-seconds:300}")
    private long lockoutDurationSeconds = 300L;

    public long getLockoutRemainingSeconds(String username) {
        if (maxAttempts <= 0 || lockoutDurationSeconds <= 0) {
            return 0L;
        }
        String key = normalize(username);
        if (key == null) {
            return 0L;
        }
        AttemptState state = attempts.get(key);
        if (state == null) {
            return 0L;
        }
        synchronized (state) {
            if (state.lockedUntil == null) {
                return 0L;
            }
            long remaining = state.lockedUntil.getEpochSecond() - Instant.now().getEpochSecond();
            if (remaining <= 0) {
                attempts.remove(key, state);
                return 0L;
            }
            return remaining;
        }
    }

    public void recordFailedAttempt(String username) {
        if (maxAttempts <= 0 || lockoutDurationSeconds <= 0) {
            return;
        }
        String key = normalize(username);
        if (key == null) {
            return;
        }
        if (attempts.size() >= MAX_TRACKED_ACCOUNTS) {
            attempts.clear();
        }
        AttemptState state = attempts.computeIfAbsent(key, ignored -> new AttemptState());
        synchronized (state) {
            Instant now = Instant.now();
            if (state.lockedUntil != null && state.lockedUntil.isBefore(now)) {
                state.failures = 0;
                state.lockedUntil = null;
            }
            state.failures++;
            state.updatedAt = now;
            if (state.failures >= maxAttempts) {
                state.lockedUntil = now.plusSeconds(lockoutDurationSeconds);
            }
        }
    }

    public void clearFailures(String username) {
        String key = normalize(username);
        if (key != null) {
            attempts.remove(key);
        }
    }

    /** Lockouts are keyed "username|ip"; this clears every IP's entry for one username. */
    public void clearFailuresForUsername(String username) {
        String key = normalize(username);
        if (key != null) {
            String prefix = key + "|";
            attempts.keySet().removeIf(k -> k.equals(key) || k.startsWith(prefix));
        }
    }

    void configure(int maxAttempts, long lockoutDurationSeconds) {
        this.maxAttempts = maxAttempts;
        this.lockoutDurationSeconds = lockoutDurationSeconds;
    }

    private static String normalize(String username) {
        if (username == null) {
            return null;
        }
        String trimmed = username.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }
}
