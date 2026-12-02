package com.dayquest.socialservice.service;

import com.dayquest.socialservice.model.FriendGroup;
import com.dayquest.socialservice.model.GroupInvite;
import com.dayquest.socialservice.model.GroupInviteStatus;
import com.dayquest.socialservice.model.GroupMember;
import com.dayquest.socialservice.model.GroupRole;
import com.dayquest.socialservice.repository.FriendGroupRepository;
import com.dayquest.socialservice.repository.GroupInviteRepository;
import com.dayquest.socialservice.repository.GroupMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("GroupService")
class GroupServiceTest {

    @Mock
    private FriendGroupRepository groupRepository;
    @Mock
    private GroupMemberRepository memberRepository;
    @Mock
    private GroupInviteRepository inviteRepository;
    @Mock
    private FriendshipService friendshipService;
    @Mock
    private UserBlockService userBlockService;

    private GroupService groupService;

    private final UUID groupId = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID friend = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        groupService = new GroupService(groupRepository, memberRepository, inviteRepository,
                friendshipService, userBlockService);
    }

    private GroupMember member(UUID user, GroupRole role) {
        GroupMember m = new GroupMember();
        m.setGroupId(groupId);
        m.setUserUuid(user);
        m.setRole(role);
        return m;
    }

    private void callerIsMember(UUID user, GroupRole role) {
        when(memberRepository.findByGroupIdAndUserUuid(groupId, user)).thenReturn(Optional.of(member(user, role)));
    }

    private static HttpStatus statusOf(ResponseStatusException e) {
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    @Test
    @DisplayName("Creating a group makes the creator its owner")
    void createMakesOwner() {
        when(groupRepository.save(any(FriendGroup.class))).thenAnswer(inv -> {
            FriendGroup g = inv.getArgument(0);
            g.setId(groupId);
            return g;
        });

        FriendGroup group = groupService.createGroup(owner, "  Crew  ", " ");

        assertEquals("Crew", group.getName());
        assertNull(group.getDescription());
        ArgumentCaptor<GroupMember> saved = ArgumentCaptor.forClass(GroupMember.class);
        verify(memberRepository).save(saved.capture());
        assertEquals(owner, saved.getValue().getUserUuid());
        assertEquals(GroupRole.OWNER, saved.getValue().getRole());
    }

    @Test
    @DisplayName("Inviting a friend creates a pending invite")
    void inviteFriend() {
        callerIsMember(owner, GroupRole.OWNER);
        when(friendshipService.areFriends(owner, friend)).thenReturn(true);
        when(inviteRepository.findByGroupIdAndInviteeUuid(groupId, friend)).thenReturn(Optional.empty());
        when(memberRepository.countByGroupId(groupId)).thenReturn(1L);
        when(inviteRepository.save(any(GroupInvite.class))).thenAnswer(inv -> inv.getArgument(0));

        GroupInvite invite = groupService.invite(groupId, owner, friend);

        assertEquals(GroupInviteStatus.PENDING, invite.getStatus());
        assertEquals(friend, invite.getInviteeUuid());
    }

    @Test
    @DisplayName("Non-friends cannot be invited")
    void inviteNonFriendRejected() {
        callerIsMember(owner, GroupRole.OWNER);
        when(friendshipService.areFriends(owner, friend)).thenReturn(false);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> groupService.invite(groupId, owner, friend));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(e));
        verify(inviteRepository, never()).save(any());
    }

    @Test
    @DisplayName("Blocked users cannot be invited")
    void inviteBlockedRejected() {
        callerIsMember(owner, GroupRole.OWNER);
        when(friendshipService.areFriends(owner, friend)).thenReturn(true);
        when(userBlockService.isBlockedEitherWay(owner, friend)).thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> groupService.invite(groupId, owner, friend));
        verify(inviteRepository, never()).save(any());
    }

    @Test
    @DisplayName("Outsiders cannot invite and get 404")
    void outsiderCannotInvite() {
        when(memberRepository.findByGroupIdAndUserUuid(groupId, owner)).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> groupService.invite(groupId, owner, friend));
        assertEquals(HttpStatus.NOT_FOUND, statusOf(e));
    }

    @Test
    @DisplayName("A full group (members plus pending invites) rejects new invites")
    void fullGroupRejected() {
        callerIsMember(owner, GroupRole.OWNER);
        when(friendshipService.areFriends(owner, friend)).thenReturn(true);
        when(inviteRepository.findByGroupIdAndInviteeUuid(groupId, friend)).thenReturn(Optional.empty());
        when(memberRepository.countByGroupId(groupId)).thenReturn(15L);
        when(inviteRepository.countByGroupIdAndStatus(groupId, GroupInviteStatus.PENDING)).thenReturn(5L);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> groupService.invite(groupId, owner, friend));
        assertEquals(HttpStatus.CONFLICT, statusOf(e));
    }

    @Test
    @DisplayName("Accepting an invite adds the invitee as member")
    void acceptInvite() {
        UUID inviteId = UUID.randomUUID();
        GroupInvite invite = new GroupInvite();
        invite.setId(inviteId);
        invite.setGroupId(groupId);
        invite.setInviteeUuid(friend);
        invite.setStatus(GroupInviteStatus.PENDING);
        FriendGroup group = new FriendGroup();
        group.setId(groupId);
        when(inviteRepository.findById(inviteId)).thenReturn(Optional.of(invite));
        when(groupRepository.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepository.countByGroupId(groupId)).thenReturn(1L);

        groupService.acceptInvite(inviteId, friend);

        assertEquals(GroupInviteStatus.ACCEPTED, invite.getStatus());
        ArgumentCaptor<GroupMember> saved = ArgumentCaptor.forClass(GroupMember.class);
        verify(memberRepository).save(saved.capture());
        assertEquals(GroupRole.MEMBER, saved.getValue().getRole());
    }

    @Test
    @DisplayName("Someone else's invite cannot be accepted")
    void acceptForeignInvite() {
        UUID inviteId = UUID.randomUUID();
        GroupInvite invite = new GroupInvite();
        invite.setGroupId(groupId);
        invite.setInviteeUuid(friend);
        invite.setStatus(GroupInviteStatus.PENDING);
        when(inviteRepository.findById(inviteId)).thenReturn(Optional.of(invite));

        assertThrows(ResponseStatusException.class, () -> groupService.acceptInvite(inviteId, owner));
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("A plain member cannot kick others")
    void memberCannotKick() {
        callerIsMember(friend, GroupRole.MEMBER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> groupService.removeMember(groupId, friend, owner));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(e));
    }

    @Test
    @DisplayName("When the owner leaves, the longest-standing member becomes owner")
    void ownerLeavingPassesOwnership() {
        GroupMember ownerMembership = member(owner, GroupRole.OWNER);
        GroupMember heir = member(friend, GroupRole.MEMBER);
        FriendGroup group = new FriendGroup();
        group.setId(groupId);
        group.setOwnerUuid(owner);
        when(memberRepository.findByGroupIdAndUserUuid(groupId, owner)).thenReturn(Optional.of(ownerMembership));
        when(memberRepository.findByGroupIdOrderByJoinedAtAsc(groupId)).thenReturn(List.of(heir));
        when(groupRepository.findById(groupId)).thenReturn(Optional.of(group));

        groupService.removeMember(groupId, owner, owner);

        verify(memberRepository).delete(ownerMembership);
        assertEquals(GroupRole.OWNER, heir.getRole());
        assertEquals(friend, group.getOwnerUuid());
    }

    @Test
    @DisplayName("When the last member leaves, the group is deleted")
    void lastMemberLeavingDeletesGroup() {
        GroupMember ownerMembership = member(owner, GroupRole.OWNER);
        when(memberRepository.findByGroupIdAndUserUuid(groupId, owner)).thenReturn(Optional.of(ownerMembership));
        when(memberRepository.findByGroupIdOrderByJoinedAtAsc(groupId)).thenReturn(List.of());

        groupService.removeMember(groupId, owner, owner);

        verify(groupRepository).deleteById(groupId);
    }
}
