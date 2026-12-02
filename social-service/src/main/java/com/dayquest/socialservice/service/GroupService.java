package com.dayquest.socialservice.service;

import com.dayquest.socialservice.dto.GroupDTOs.GroupDTO;
import com.dayquest.socialservice.dto.GroupDTOs.InviteDTO;
import com.dayquest.socialservice.dto.GroupDTOs.MemberDTO;
import com.dayquest.socialservice.model.FriendGroup;
import com.dayquest.socialservice.model.GroupInvite;
import com.dayquest.socialservice.model.GroupInviteStatus;
import com.dayquest.socialservice.model.GroupMember;
import com.dayquest.socialservice.model.GroupRole;
import com.dayquest.socialservice.repository.FriendGroupRepository;
import com.dayquest.socialservice.repository.GroupInviteRepository;
import com.dayquest.socialservice.repository.GroupMemberRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Friend groups: create, invite friends, accept/decline, leave/kick.
 *
 * <p>Rules: only members invite, only friends of the inviter can be invited,
 * nobody blocked either way, at most {@link FriendGroup#MAX_MEMBERS} members
 * (pending invites count toward the cap so a group cannot be over-invited).
 * When the owner leaves, the longest-standing member becomes owner; when the
 * last member leaves, the group is deleted.</p>
 */
@Service
public class GroupService {

    private static final Logger logger = LoggerFactory.getLogger(GroupService.class);

    private final FriendGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupInviteRepository inviteRepository;
    private final FriendshipService friendshipService;
    private final UserBlockService userBlockService;

    public GroupService(FriendGroupRepository groupRepository,
                        GroupMemberRepository memberRepository,
                        GroupInviteRepository inviteRepository,
                        FriendshipService friendshipService,
                        UserBlockService userBlockService) {
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.inviteRepository = inviteRepository;
        this.friendshipService = friendshipService;
        this.userBlockService = userBlockService;
    }

    @Transactional
    public FriendGroup createGroup(UUID ownerUuid, String name, String description) {
        FriendGroup group = new FriendGroup();
        group.setName(name.trim());
        group.setDescription(blankToNull(description));
        group.setOwnerUuid(ownerUuid);
        group = groupRepository.save(group);
        addMember(group.getId(), ownerUuid, GroupRole.OWNER);
        logger.info("User {} created group {}", ownerUuid, group.getId());
        return group;
    }

    public List<FriendGroup> getGroupsOf(UUID userUuid) {
        return groupRepository.findGroupsOfUser(userUuid);
    }

    /** The group, if {@code userUuid} is a member; 404 otherwise (no existence leak). */
    public FriendGroup getGroupForMember(UUID groupId, UUID userUuid) {
        requireMembership(groupId, userUuid);
        return groupRepository.findById(groupId).orElseThrow(GroupService::notFound);
    }

    public Optional<GroupMember> getMembership(UUID groupId, UUID userUuid) {
        return memberRepository.findByGroupIdAndUserUuid(groupId, userUuid);
    }

    @Transactional
    public FriendGroup updateGroup(UUID groupId, UUID userUuid, String name, String description) {
        requireOwner(groupId, userUuid);
        FriendGroup group = groupRepository.findById(groupId).orElseThrow(GroupService::notFound);
        if (name != null && !name.isBlank()) {
            group.setName(name.trim());
        }
        if (description != null) {
            group.setDescription(blankToNull(description));
        }
        return groupRepository.save(group);
    }

    @Transactional
    public void deleteGroup(UUID groupId, UUID userUuid) {
        requireOwner(groupId, userUuid);
        groupRepository.deleteById(groupId);
        logger.info("User {} deleted group {}", userUuid, groupId);
    }

    @Transactional
    public GroupInvite invite(UUID groupId, UUID inviterUuid, UUID inviteeUuid) {
        requireMembership(groupId, inviterUuid);
        if (inviterUuid.equals(inviteeUuid)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot invite yourself");
        }
        if (memberRepository.existsByGroupIdAndUserUuid(groupId, inviteeUuid)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User is already a member");
        }
        if (!friendshipService.areFriends(inviterUuid, inviteeUuid)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only invite friends");
        }
        if (userBlockService.isBlockedEitherWay(inviterUuid, inviteeUuid)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only invite friends");
        }

        Optional<GroupInvite> existing = inviteRepository.findByGroupIdAndInviteeUuid(groupId, inviteeUuid);
        if (existing.isPresent() && existing.get().getStatus() == GroupInviteStatus.PENDING) {
            return existing.get();
        }
        long seats = memberRepository.countByGroupId(groupId)
                + inviteRepository.countByGroupIdAndStatus(groupId, GroupInviteStatus.PENDING);
        if (seats >= FriendGroup.MAX_MEMBERS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Group is full");
        }

        // A declined (or left-and-accepted) invite row is reused, the unique key allows one per invitee.
        GroupInvite invite = existing.orElseGet(GroupInvite::new);
        invite.setGroupId(groupId);
        invite.setInviterUuid(inviterUuid);
        invite.setInviteeUuid(inviteeUuid);
        invite.setStatus(GroupInviteStatus.PENDING);
        return inviteRepository.save(invite);
    }

    public List<GroupInvite> getPendingInvites(UUID inviteeUuid) {
        return inviteRepository.findByInviteeUuidAndStatusOrderByCreatedAtDesc(inviteeUuid, GroupInviteStatus.PENDING);
    }

    public List<GroupInvite> getPendingInvitesOfGroup(UUID groupId, UUID userUuid) {
        requireMembership(groupId, userUuid);
        return inviteRepository.findByGroupIdAndStatus(groupId, GroupInviteStatus.PENDING);
    }

    @Transactional
    public FriendGroup acceptInvite(UUID inviteId, UUID userUuid) {
        GroupInvite invite = pendingInviteFor(inviteId, userUuid);
        FriendGroup group = groupRepository.findById(invite.getGroupId()).orElseThrow(GroupService::notFound);
        if (memberRepository.countByGroupId(group.getId()) >= FriendGroup.MAX_MEMBERS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Group is full");
        }
        invite.setStatus(GroupInviteStatus.ACCEPTED);
        inviteRepository.save(invite);
        if (!memberRepository.existsByGroupIdAndUserUuid(group.getId(), userUuid)) {
            addMember(group.getId(), userUuid, GroupRole.MEMBER);
        }
        logger.info("User {} joined group {}", userUuid, group.getId());
        return group;
    }

    @Transactional
    public void declineInvite(UUID inviteId, UUID userUuid) {
        GroupInvite invite = pendingInviteFor(inviteId, userUuid);
        invite.setStatus(GroupInviteStatus.DECLINED);
        inviteRepository.save(invite);
    }

    /**
     * Removes {@code targetUuid} from the group. Members may remove themselves
     * (leave); the owner may remove anyone.
     */
    @Transactional
    public void removeMember(UUID groupId, UUID actorUuid, UUID targetUuid) {
        GroupMember actor = requireMembership(groupId, actorUuid);
        boolean leaving = actorUuid.equals(targetUuid);
        if (!leaving && actor.getRole() != GroupRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can remove members");
        }
        GroupMember target = memberRepository.findByGroupIdAndUserUuid(groupId, targetUuid)
                .orElseThrow(GroupService::notFound);
        removeMembership(target);
    }

    /** Leaves every group and drops every invite of a deleted user. */
    @Transactional
    public void removeUserEverywhere(UUID userUuid) {
        for (GroupMember membership : memberRepository.findByUserUuid(userUuid)) {
            removeMembership(membership);
        }
        inviteRepository.deleteAllForUser(userUuid);
    }

    private void removeMembership(GroupMember membership) {
        UUID groupId = membership.getGroupId();
        memberRepository.delete(membership);
        memberRepository.flush();

        // Drop the old invite row so the user can be invited again later.
        inviteRepository.findByGroupIdAndInviteeUuid(groupId, membership.getUserUuid())
                .ifPresent(inviteRepository::delete);

        List<GroupMember> remaining = memberRepository.findByGroupIdOrderByJoinedAtAsc(groupId);
        if (remaining.isEmpty()) {
            groupRepository.deleteById(groupId);
            logger.info("Group {} deleted, last member left", groupId);
            return;
        }
        if (membership.getRole() == GroupRole.OWNER) {
            GroupMember heir = remaining.get(0);
            heir.setRole(GroupRole.OWNER);
            memberRepository.save(heir);
            groupRepository.findById(groupId).ifPresent(group -> {
                group.setOwnerUuid(heir.getUserUuid());
                groupRepository.save(group);
            });
            logger.info("Group {} ownership passed to {}", groupId, heir.getUserUuid());
        }
    }

    public GroupDTO toDTO(FriendGroup group, UUID viewerUuid, boolean withMembers) {
        List<GroupMember> members = memberRepository.findByGroupIdOrderByJoinedAtAsc(group.getId());
        GroupRole myRole = members.stream()
                .filter(m -> m.getUserUuid().equals(viewerUuid))
                .map(GroupMember::getRole)
                .findFirst()
                .orElse(null);
        List<MemberDTO> memberDtos = withMembers
                ? members.stream().map(m -> new MemberDTO(m.getUserUuid(), m.getRole(), m.getJoinedAt())).toList()
                : List.of();
        return new GroupDTO(group.getId(), group.getName(), group.getDescription(), group.getOwnerUuid(),
                members.size(), myRole, memberDtos, group.getCreatedAt());
    }

    public InviteDTO toDTO(GroupInvite invite) {
        String groupName = groupRepository.findById(invite.getGroupId()).map(FriendGroup::getName).orElse(null);
        return new InviteDTO(invite.getId(), invite.getGroupId(), groupName, invite.getInviterUuid(),
                invite.getInviteeUuid(), invite.getStatus(), invite.getCreatedAt());
    }

    private GroupMember requireMembership(UUID groupId, UUID userUuid) {
        return memberRepository.findByGroupIdAndUserUuid(groupId, userUuid)
                .orElseThrow(GroupService::notFound);
    }

    private void requireOwner(UUID groupId, UUID userUuid) {
        if (requireMembership(groupId, userUuid).getRole() != GroupRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can do this");
        }
    }

    private GroupInvite pendingInviteFor(UUID inviteId, UUID userUuid) {
        GroupInvite invite = inviteRepository.findById(inviteId).orElseThrow(GroupService::notFound);
        if (!invite.getInviteeUuid().equals(userUuid) || invite.getStatus() != GroupInviteStatus.PENDING) {
            throw notFound();
        }
        return invite;
    }

    private void addMember(UUID groupId, UUID userUuid, GroupRole role) {
        GroupMember member = new GroupMember();
        member.setGroupId(groupId);
        member.setUserUuid(userUuid);
        member.setRole(role);
        memberRepository.save(member);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found");
    }
}
