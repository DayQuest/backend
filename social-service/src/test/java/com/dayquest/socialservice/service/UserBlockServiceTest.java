package com.dayquest.socialservice.service;

import com.dayquest.socialservice.model.Friendship;
import com.dayquest.socialservice.model.UserBlock;
import com.dayquest.socialservice.repository.FriendshipRepository;
import com.dayquest.socialservice.repository.GroupInviteRepository;
import com.dayquest.socialservice.repository.UserBlockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserBlockService")
class UserBlockServiceTest {

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private FriendshipRepository friendshipRepository;

    @Mock
    private GroupInviteRepository groupInviteRepository;

    private UserBlockService userBlockService;

    @BeforeEach
    void setUp() {
        userBlockService = new UserBlockService(userBlockRepository, friendshipRepository, groupInviteRepository);
    }

    @Test
    @DisplayName("Blocking stores a block and removes an existing friendship")
    void blockRemovesFriendship() {
        UUID blocker = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        Friendship friendship = new Friendship();
        friendship.setUserUuid(blocker);
        friendship.setFriendUuid(blocked);

        when(friendshipRepository.findFriendshipBetween(blocker, blocked))
                .thenReturn(Optional.of(friendship));
        when(userBlockRepository.findByBlockerUuidAndBlockedUuid(blocker, blocked))
                .thenReturn(Optional.empty());
        when(userBlockRepository.save(any(UserBlock.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UserBlock result = userBlockService.blockUser(blocker, blocked);

        assertEquals(blocker, result.getBlockerUuid());
        assertEquals(blocked, result.getBlockedUuid());
        verify(friendshipRepository).delete(friendship);
        verify(userBlockRepository).save(any(UserBlock.class));
    }

    @Test
    @DisplayName("Blocking twice is idempotent")
    void blockIsIdempotent() {
        UUID blocker = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        UserBlock existing = new UserBlock();
        existing.setBlockerUuid(blocker);
        existing.setBlockedUuid(blocked);

        when(friendshipRepository.findFriendshipBetween(blocker, blocked))
                .thenReturn(Optional.empty());
        when(userBlockRepository.findByBlockerUuidAndBlockedUuid(blocker, blocked))
                .thenReturn(Optional.of(existing));

        UserBlock result = userBlockService.blockUser(blocker, blocked);

        assertSame(existing, result);
        verify(userBlockRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects self-block")
    void rejectsSelfBlock() {
        UUID user = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class,
                () -> userBlockService.blockUser(user, user));
        verifyNoInteractions(userBlockRepository);
    }

    @Test
    @DisplayName("Unblock returns false when no block exists")
    void unblockMissingReturnsFalse() {
        UUID blocker = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        when(userBlockRepository.findByBlockerUuidAndBlockedUuid(blocker, blocked))
                .thenReturn(Optional.empty());

        assertFalse(userBlockService.unblockUser(blocker, blocked));
        verify(userBlockRepository, never()).delete(any());
    }

    @Test
    @DisplayName("Unblock deletes the block")
    void unblockDeletes() {
        UUID blocker = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        UserBlock existing = new UserBlock();
        when(userBlockRepository.findByBlockerUuidAndBlockedUuid(blocker, blocked))
                .thenReturn(Optional.of(existing));

        assertTrue(userBlockService.unblockUser(blocker, blocked));
        verify(userBlockRepository).delete(existing);
    }

    @Test
    @DisplayName("Hidden IDs include both directions")
    void hiddenIdsComeFromRepository() {
        UUID user = UUID.randomUUID();
        List<UUID> hidden = List.of(UUID.randomUUID(), UUID.randomUUID());
        when(userBlockRepository.findHiddenUserIds(user)).thenReturn(hidden);

        assertEquals(hidden, userBlockService.getHiddenUserIds(user));
        assertTrue(userBlockService.getHiddenUserIdsAsSet(user).containsAll(hidden));
    }

    @Test
    @DisplayName("Blocked-either-way detects both directions")
    void blockedEitherWay() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(userBlockRepository.existsByBlockerUuidAndBlockedUuid(a, b)).thenReturn(false);
        when(userBlockRepository.existsByBlockerUuidAndBlockedUuid(b, a)).thenReturn(true);

        assertTrue(userBlockService.isBlockedEitherWay(a, b));
    }
}
