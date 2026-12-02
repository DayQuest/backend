package com.dayquest.questservice.controllers;

import com.dayquest.questservice.dto.GroupQuestDTOs.CreateGroupQuestRequest;
import com.dayquest.questservice.dto.GroupQuestDTOs.GroupDailyQuestDTO;
import com.dayquest.questservice.dto.GroupQuestDTOs.GroupQuestDTO;
import com.dayquest.questservice.services.GroupQuestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * A friend group's quest pool and quest of the day. Members only: membership
 * is checked against social-service, non-members get 404.
 */
@RestController
@RequestMapping("/quests/groups/{groupId}")
@Tag(name = "Group quests", description = "Quest pool and daily quest of a friend group")
public class GroupQuestController {

    private final GroupQuestService groupQuestService;

    public GroupQuestController(GroupQuestService groupQuestService) {
        this.groupQuestService = groupQuestService;
    }

    @GetMapping("/pool")
    @Operation(summary = "List the group's quest pool")
    public ResponseEntity<List<GroupQuestDTO>> getPool(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") UUID userId) {
        return ResponseEntity.ok(groupQuestService.getPool(groupId, userId));
    }

    @PostMapping("/pool")
    @Operation(summary = "Add a quest to the group's pool (any member)")
    public ResponseEntity<GroupQuestDTO> addToPool(
            @PathVariable UUID groupId,
            @Valid @RequestBody CreateGroupQuestRequest request,
            @RequestHeader("X-User-Id") UUID userId,
            @RequestHeader(value = "X-Username", required = false) String username) {
        GroupQuestDTO created = groupQuestService.addToPool(
                groupId, userId, username, request.title(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/pool/{questId}")
    @Operation(summary = "Remove a quest from the pool (its creator or the group owner)")
    public ResponseEntity<Void> removeFromPool(
            @PathVariable UUID groupId,
            @PathVariable UUID questId,
            @RequestHeader("X-User-Id") UUID userId) {
        groupQuestService.removeFromPool(groupId, userId, questId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/today")
    @Operation(summary = "Today's group quest, the same for every member; 204 when the pool is empty")
    public ResponseEntity<GroupDailyQuestDTO> getToday(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") UUID userId) {
        return groupQuestService.getToday(groupId, userId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/history")
    @Operation(summary = "The group's quests of the last days (default 7, max 60)")
    public ResponseEntity<List<GroupDailyQuestDTO>> getHistory(
            @PathVariable UUID groupId,
            @RequestParam(defaultValue = "7") int days,
            @RequestHeader("X-User-Id") UUID userId) {
        return ResponseEntity.ok(groupQuestService.getHistory(groupId, userId, days));
    }
}
