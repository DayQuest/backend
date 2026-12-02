package com.dayquest.socialservice.dto;

import com.dayquest.socialservice.model.GroupInviteStatus;
import com.dayquest.socialservice.model.GroupRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Request and response shapes for the friend-group endpoints. */
public final class GroupDTOs {

    private GroupDTOs() {
    }

    public record CreateGroupRequest(
            @NotBlank @Size(max = 60) String name,
            @Size(max = 300) String description) {
    }

    public record UpdateGroupRequest(
            @Size(min = 1, max = 60) String name,
            @Size(max = 300) String description) {
    }

    public record MemberDTO(UUID userUuid, GroupRole role, LocalDateTime joinedAt) {
    }

    public record GroupDTO(
            UUID id,
            String name,
            String description,
            UUID ownerUuid,
            int memberCount,
            GroupRole myRole,
            List<MemberDTO> members,
            LocalDateTime createdAt) {
    }

    public record InviteDTO(
            UUID id,
            UUID groupId,
            String groupName,
            UUID inviterUuid,
            UUID inviteeUuid,
            GroupInviteStatus status,
            LocalDateTime createdAt) {
    }

    /** What quest- and video-service need to authorize a request. */
    public record MembershipDTO(UUID groupId, UUID userUuid, GroupRole role) {
    }
}
