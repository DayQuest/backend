package com.dayquest.userservice.controllers;

import com.dayquest.common.dto.AuthTokenResponse;
import com.dayquest.common.dto.LoginResponse;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.*;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.services.TwoFactorService;
import com.dayquest.userservice.services.UserServiceJwtService;
import com.dayquest.userservice.services.UserSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/auth/2fa")
@Tag(name = "Two-Factor Authentication", description = "TOTP and Email 2FA setup, verification, and management")
public class TwoFactorController {

    private final TwoFactorService twoFactorService;
    private final UserServiceJwtService jwtService;
    private final UserSessionService userSessionService;

    public TwoFactorController(TwoFactorService twoFactorService, UserServiceJwtService jwtService) {
        this(twoFactorService, jwtService, null);
    }

    @Autowired
    public TwoFactorController(
            TwoFactorService twoFactorService,
            UserServiceJwtService jwtService,
            UserSessionService userSessionService) {
        this.twoFactorService = twoFactorService;
        this.jwtService = jwtService;
        this.userSessionService = userSessionService;
    }

    @GetMapping("/status")
    @Operation(summary = "Get current user's 2FA status")
    public ResponseEntity<?> getStatus(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        return ResponseEntity.ok(twoFactorService.getStatus(userId));
    }

    @PostMapping("/setup")
    @Operation(summary = "Start 2FA setup (TOTP secret + otpauth URL, or send Email setup OTP)")
    public ResponseEntity<?> setup(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) TwoFactorSetupRequest request) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        try {
            TwoFactorSetupRequest effective = request != null ? request : new TwoFactorSetupRequest();
            return ResponseEntity.ok(twoFactorService.setup(userId, effective.getMethod()));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/enable")
    @Operation(summary = "Verify setup code, enable 2FA, and return one-time recovery codes")
    public ResponseEntity<?> enable(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @Valid @RequestBody TwoFactorEnableRequest request) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        try {
            return ResponseEntity.ok(twoFactorService.enable(userId, request.getMethod(), request.getCode()));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/disable/request-code")
    @Operation(summary = "Request a verification email code to disable Email 2FA")
    public ResponseEntity<?> requestDisableCode(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        try {
            twoFactorService.requestDisableEmailCode(userId);
            return ResponseEntity.ok(Map.of("message", "Verification code sent to your email"));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/disable")
    @Operation(summary = "Disable 2FA after verifying current password or valid 2FA/recovery code")
    public ResponseEntity<?> disable(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) TwoFactorDisableRequest request) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        try {
            String password = request != null ? request.getPassword() : null;
            String code = request != null ? request.getCode() : null;
            twoFactorService.disable(userId, password, code);
            return ResponseEntity.ok(Map.of("enabled", false, "message", "Two-factor authentication disabled"));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getReason() != null ? e.getReason() : "Unauthorized"));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/recovery-codes/regenerate")
    @Operation(summary = "Regenerate 8 single-use recovery codes")
    public ResponseEntity<?> regenerateRecoveryCodes(
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) TwoFactorDisableRequest request) {
        UUID userId = resolveUserId(userIdHeader, authHeader);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        try {
            String password = request != null ? request.getPassword() : null;
            String code = request != null ? request.getCode() : null;
            List<String> codes = twoFactorService.regenerateRecoveryCodes(userId, password, code);
            return ResponseEntity.ok(Map.of("recoveryCodes", codes));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getReason() != null ? e.getReason() : "Unauthorized"));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    public ResponseEntity<LoginResponse> verifyLogin(TwoFactorVerifyRequest request) {
        return verifyLogin(request, null);
    }

    @PostMapping("/verify")
    @Operation(summary = "Verify 2FA login challenge and issue JWT token pair", security = {})
    public ResponseEntity<LoginResponse> verifyLogin(
            @Valid @RequestBody TwoFactorVerifyRequest request,
            HttpServletRequest httpRequest) {
        try {
            User user = twoFactorService.verifyLoginChallenge(request.getChallengeToken(), request.getCode());
            AuthTokenResponse tokens = userSessionService != null
                    ? userSessionService.createSession(user, resolveDeviceInfo(httpRequest), resolveClientIp(httpRequest))
                    : jwtService.generateTokenPair(user);
            return ResponseEntity.ok(LoginResponse.success(user.getUuid(), user.getUsername(), tokens));
        } catch (InvalidRequestException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(LoginResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/resend")
    @Operation(summary = "Resend Email OTP for an active 2FA login challenge", security = {})
    public ResponseEntity<?> resendLoginCode(@Valid @RequestBody TwoFactorResendRequest request) {
        try {
            twoFactorService.resendLoginCode(request.getChallengeToken());
            return ResponseEntity.ok(Map.of("message", "Verification code resent"));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getReason() != null ? e.getReason() : "Rate limit exceeded"));
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private UUID resolveUserId(String userIdHeader, String authHeader) {
        if (userIdHeader != null && !userIdHeader.isBlank()) {
            try {
                return UUID.fromString(userIdHeader.trim());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                return jwtService.extractUserId(authHeader.substring(7));
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String resolveDeviceInfo(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String ua = request.getHeader("User-Agent");
        return (ua != null && !ua.isBlank()) ? ua.trim() : null;
    }
}
