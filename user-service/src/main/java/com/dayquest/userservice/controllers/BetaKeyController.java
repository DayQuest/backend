package com.dayquest.userservice.controllers;

import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.BetaKeyDTO;
import com.dayquest.userservice.dto.BetaKeyValidationRequest;
import com.dayquest.userservice.dto.CreateBetaKeyRequest;
import com.dayquest.userservice.services.BetaKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/auth/beta")
@Tag(name = "Beta Keys", description = "Beta key validation and admin management")
public class BetaKeyController {

    private final BetaKeyService betaKeyService;

    public BetaKeyController(BetaKeyService betaKeyService) {
        this.betaKeyService = betaKeyService;
    }

    @PostMapping("/is-valid")
    @Operation(summary = "Check whether a beta key is valid and available", security = {})
    public ResponseEntity<Boolean> isValid(@RequestBody(required = false) BetaKeyValidationRequest request) {
        String rawKey = request != null ? request.getBetaKey() : null;
        return ResponseEntity.ok(betaKeyService.isKeyValid(rawKey));
    }

    @PostMapping("/keys")
    @Operation(summary = "Create one or more beta keys (admin)")
    public ResponseEntity<?> createKeys(
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles,
            @Valid @RequestBody(required = false) CreateBetaKeyRequest request) {
        if (!hasAdminRole(roles)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required"));
        }

        try {
            CreateBetaKeyRequest effective = request != null ? request : new CreateBetaKeyRequest();
            List<BetaKeyDTO> created = betaKeyService.createKeys(effective);
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (InvalidRequestException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/keys")
    @Operation(summary = "List all beta keys and redemptions (admin)")
    public ResponseEntity<?> listKeys(
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!hasAdminRole(roles)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required"));
        }
        return ResponseEntity.ok(betaKeyService.listKeys());
    }

    @DeleteMapping("/keys/{id}")
    @Operation(summary = "Delete unused beta key or soft-revoke redeemed beta key (admin)")
    public ResponseEntity<?> deleteKey(
            @PathVariable UUID id,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!hasAdminRole(roles)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required"));
        }

        String action = betaKeyService.deleteOrRevokeKey(id);
        if (action == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(Map.of("id", id, "action", action));
    }

    private boolean hasAdminRole(String rolesHeader) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        return Arrays.stream(rolesHeader.split(","))
                .map(String::trim)
                .anyMatch("ROLE_ADMIN"::equals);
    }
}
