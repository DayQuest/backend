package com.dayquest.socialservice.controller;

import com.dayquest.socialservice.dto.BlockedUserDTO;
import com.dayquest.socialservice.service.UserBlockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/friends")
@Tag(name = "Blocks", description = "User blocking endpoints")
public class UserBlockController {

    private final UserBlockService userBlockService;

    public UserBlockController(UserBlockService userBlockService) {
        this.userBlockService = userBlockService;
    }

    @PostMapping("/block/{blockedUuid}")
    @Operation(summary = "Block a user")
    public ResponseEntity<?> blockUser(
            @PathVariable UUID blockedUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {

        UUID userUuid = UUID.fromString(userIdHeader);
        if (userUuid.equals(blockedUuid)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Cannot block yourself"));
        }

        BlockedUserDTO block = userBlockService.toDTO(
                userBlockService.blockUser(userUuid, blockedUuid));
        return ResponseEntity.ok(Map.of(
                "message", "User blocked",
                "block", block));
    }

    @DeleteMapping("/block/{blockedUuid}")
    @Operation(summary = "Unblock a user")
    public ResponseEntity<?> unblockUser(
            @PathVariable UUID blockedUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {

        UUID userUuid = UUID.fromString(userIdHeader);
        boolean removed = userBlockService.unblockUser(userUuid, blockedUuid);
        if (!removed) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "User is not blocked"));
        }
        return ResponseEntity.ok(Map.of("message", "User unblocked"));
    }

    @GetMapping("/blocked")
    @Operation(summary = "List users blocked by the current user")
    public ResponseEntity<Page<BlockedUserDTO>> listBlocked(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("X-User-Id") String userIdHeader) {

        UUID userUuid = UUID.fromString(userIdHeader);
        int effectivePage = Math.max(page, 0);
        int effectiveSize = Math.min(Math.max(size, 1), 100);
        Page<BlockedUserDTO> blocked =
                userBlockService.listBlocked(userUuid, PageRequest.of(effectivePage, effectiveSize));
        return ResponseEntity.ok(blocked);
    }

    @GetMapping("/blocked/ids")
    @Operation(summary = "List user UUIDs whose content is hidden from the current user (internal)")
    public ResponseEntity<List<UUID>> hiddenUserIds(
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        return ResponseEntity.ok(userBlockService.getHiddenUserIds(userUuid));
    }

    @GetMapping("/block/status/{otherUserUuid}")
    @Operation(summary = "Get block status with another user")
    public ResponseEntity<Map<String, Boolean>> getBlockStatus(
            @PathVariable UUID otherUserUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {

        UUID userUuid = UUID.fromString(userIdHeader);
        boolean blocked = userBlockService.hasBlocked(userUuid, otherUserUuid);
        boolean blockedBy = userBlockService.hasBlocked(otherUserUuid, userUuid);
        return ResponseEntity.ok(Map.of(
                "blocked", blocked,
                "blockedBy", blockedBy,
                "hidden", blocked || blockedBy));
    }
}
