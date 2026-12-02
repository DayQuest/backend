package com.dayquest.socialservice.service;

import com.dayquest.socialservice.model.Friendship;
import com.dayquest.socialservice.model.FriendshipStatus;
import com.dayquest.socialservice.repository.FriendshipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("FriendshipService")
class FriendshipServiceTest {

    @Mock
    private FriendshipRepository friendshipRepository;

    private FriendshipService friendshipService;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        friendshipService = new FriendshipService(friendshipRepository);
    }

    private Friendship friendship(UUID from, UUID to, FriendshipStatus status) {
        Friendship f = new Friendship();
        f.setUserUuid(from);
        f.setFriendUuid(to);
        f.setStatus(status);
        return f;
    }

    @Test
    @DisplayName("Requesting someone who already requested you accepts their request")
    void mutualRequestAccepts() {
        Friendship theirs = friendship(bob, alice, FriendshipStatus.PENDING);
        when(friendshipRepository.findFriendshipBetween(alice, bob)).thenReturn(Optional.of(theirs));
        when(friendshipRepository.save(any(Friendship.class))).thenAnswer(inv -> inv.getArgument(0));

        Friendship result = friendshipService.sendFriendRequest(alice, bob);

        assertEquals(FriendshipStatus.ACCEPTED, result.getStatus());
    }

    @Test
    @DisplayName("A declined request can be sent again")
    void declinedCanBeResent() {
        Friendship declined = friendship(alice, bob, FriendshipStatus.DECLINED);
        when(friendshipRepository.findFriendshipBetween(bob, alice)).thenReturn(Optional.of(declined));
        when(friendshipRepository.save(any(Friendship.class))).thenAnswer(inv -> inv.getArgument(0));

        Friendship result = friendshipService.sendFriendRequest(bob, alice);

        assertEquals(FriendshipStatus.PENDING, result.getStatus());
        assertEquals(bob, result.getUserUuid());
        assertEquals(alice, result.getFriendUuid());
    }

    @Test
    @DisplayName("Repeating your own pending request changes nothing")
    void ownPendingIsIdempotent() {
        Friendship mine = friendship(alice, bob, FriendshipStatus.PENDING);
        when(friendshipRepository.findFriendshipBetween(alice, bob)).thenReturn(Optional.of(mine));

        Friendship result = friendshipService.sendFriendRequest(alice, bob);

        assertSame(mine, result);
        assertEquals(FriendshipStatus.PENDING, result.getStatus());
        verify(friendshipRepository, never()).save(any());
    }

    @Test
    @DisplayName("areFriends is true only for accepted friendships")
    void areFriends() {
        when(friendshipRepository.findFriendshipBetween(alice, bob))
                .thenReturn(Optional.of(friendship(alice, bob, FriendshipStatus.PENDING)))
                .thenReturn(Optional.of(friendship(alice, bob, FriendshipStatus.ACCEPTED)))
                .thenReturn(Optional.empty());

        assertFalse(friendshipService.areFriends(alice, bob));
        assertTrue(friendshipService.areFriends(alice, bob));
        assertFalse(friendshipService.areFriends(alice, bob));
    }
}
