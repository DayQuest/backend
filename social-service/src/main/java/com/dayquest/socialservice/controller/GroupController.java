package com.dayquest.socialservice.controller;

import com.dayquest.socialservice.dto.GroupDTOs.CreateGroupRequest;
import com.dayquest.socialservice.dto.GroupDTOs.GroupDTO;
import com.dayquest.socialservice.dto.GroupDTOs.InviteDTO;
import com.dayquest.socialservice.dto.GroupDTOs.MembershipDTO;
import com.dayquest.socialservice.dto.GroupDTOs.UpdateGroupRequest;
import com.dayquest.socialservice.model.FriendGroup;
import com.dayquest.socialservice.model.GroupInvite;
import com.dayquest.socialservice.service.GroupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Friend groups. Every endpoint acts as the caller in {@code X-User-Id}
 * (set by the gateway from the JWT). Non-members get 404 for a group so
 * group ids don't leak whether a group exists.
 */
@RestController
@RequestMapping("/groups")
@Tag(name = "Groups", description = "Friend groups with a shared quest pool and private videos")
public class GroupController {

    private final GroupService groupService;

    public GroupController(GroupService groupService) {
        this.groupService = groupService;
    }

    @PostMapping
    @Operation(summary = "Create a group; the caller becomes its owner")
    public ResponseEntity<GroupDTO> createGroup(
            @Valid @RequestBody CreateGroupRequest request,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        FriendGroup group = groupService.createGroup(userUuid, request.name(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(groupService.toDTO(group, userUuid, true));
    }

    @GetMapping
    @Operation(summary = "List the caller's groups")
    public ResponseEntity<List<GroupDTO>> getMyGroups(@RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        List<GroupDTO> groups = groupService.getGroupsOf(userUuid).stream()
                .map(g -> groupService.toDTO(g, userUuid, false))
                .toList();
        return ResponseEntity.ok(groups);
    }

    @GetMapping("/invites")
    @Operation(summary = "List the caller's pending group invites")
    public ResponseEntity<List<InviteDTO>> getMyInvites(@RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        return ResponseEntity.ok(groupService.getPendingInvites(userUuid).stream().map(groupService::toDTO).toList());
    }

    @PostMapping("/invites/{inviteId}/accept")
    @Operation(summary = "Accept a group invite")
    public ResponseEntity<GroupDTO> acceptInvite(
            @PathVariable UUID inviteId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        FriendGroup group = groupService.acceptInvite(inviteId, userUuid);
        return ResponseEntity.ok(groupService.toDTO(group, userUuid, true));
    }

    @PostMapping("/invites/{inviteId}/decline")
    @Operation(summary = "Decline a group invite")
    public ResponseEntity<Map<String, String>> declineInvite(
            @PathVariable UUID inviteId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        groupService.declineInvite(inviteId, UUID.fromString(userIdHeader));
        return ResponseEntity.ok(Map.of("message", "Invite declined"));
    }

    @GetMapping("/{groupId}")
    @Operation(summary = "Get a group with its members (members only)")
    public ResponseEntity<GroupDTO> getGroup(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        FriendGroup group = groupService.getGroupForMember(groupId, userUuid);
        return ResponseEntity.ok(groupService.toDTO(group, userUuid, true));
    }

    @PatchMapping("/{groupId}")
    @Operation(summary = "Rename a group or change its description (owner only)")
    public ResponseEntity<GroupDTO> updateGroup(
            @PathVariable UUID groupId,
            @Valid @RequestBody UpdateGroupRequest request,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        FriendGroup group = groupService.updateGroup(groupId, userUuid, request.name(), request.description());
        return ResponseEntity.ok(groupService.toDTO(group, userUuid, true));
    }

    @DeleteMapping("/{groupId}")
    @Operation(summary = "Delete a group (owner only)")
    public ResponseEntity<Map<String, String>> deleteGroup(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        groupService.deleteGroup(groupId, UUID.fromString(userIdHeader));
        return ResponseEntity.ok(Map.of("message", "Group deleted"));
    }

    @GetMapping("/{groupId}/membership")
    @Operation(summary = "The caller's membership in a group; 404 if not a member. "
            + "Used by quest-service and video-service to authorize group requests.")
    public ResponseEntity<MembershipDTO> getMembership(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        UUID userUuid = UUID.fromString(userIdHeader);
        return groupService.getMembership(groupId, userUuid)
                .map(m -> ResponseEntity.ok(new MembershipDTO(groupId, userUuid, m.getRole())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{groupId}/invites")
    @Operation(summary = "Pending invites of a group (members only)")
    public ResponseEntity<List<InviteDTO>> getGroupInvites(
            @PathVariable UUID groupId,
            @RequestHeader("X-User-Id") String userIdHeader) {
        List<GroupInvite> invites = groupService.getPendingInvitesOfGroup(groupId, UUID.fromString(userIdHeader));
        return ResponseEntity.ok(invites.stream().map(groupService::toDTO).toList());
    }

    @PostMapping("/{groupId}/invites/{userUuid}")
    @Operation(summary = "Invite a friend to the group (members only, friends only)")
    public ResponseEntity<InviteDTO> invite(
            @PathVariable UUID groupId,
            @PathVariable UUID userUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {
        GroupInvite invite = groupService.invite(groupId, UUID.fromString(userIdHeader), userUuid);
        return ResponseEntity.status(HttpStatus.CREATED).body(groupService.toDTO(invite));
    }

    @DeleteMapping("/{groupId}/members/{userUuid}")
    @Operation(summary = "Leave the group (own uuid) or remove a member (owner only)")
    public ResponseEntity<Map<String, String>> removeMember(
            @PathVariable UUID groupId,
            @PathVariable UUID userUuid,
            @RequestHeader("X-User-Id") String userIdHeader) {
        groupService.removeMember(groupId, UUID.fromString(userIdHeader), userUuid);
        return ResponseEntity.ok(Map.of("message", "Member removed"));
    }
}
