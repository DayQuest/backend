package com.dayquest.socialservice.service;

import com.dayquest.socialservice.dto.BlockedUserDTO;
import com.dayquest.socialservice.model.UserBlock;
import com.dayquest.socialservice.repository.FriendshipRepository;
import com.dayquest.socialservice.repository.GroupInviteRepository;
import com.dayquest.socialservice.repository.UserBlockRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class UserBlockService {

    private final UserBlockRepository userBlockRepository;
    private final FriendshipRepository friendshipRepository;
    private final GroupInviteRepository groupInviteRepository;

    public UserBlockService(UserBlockRepository userBlockRepository,
                            FriendshipRepository friendshipRepository,
                            GroupInviteRepository groupInviteRepository) {
        this.userBlockRepository = userBlockRepository;
        this.friendshipRepository = friendshipRepository;
        this.groupInviteRepository = groupInviteRepository;
    }

    /**
     * Blocks {@code blockedUuid} for {@code blockerUuid}. Any existing
     * friendship or pending request between the two users is removed, and so
     * are open group invites either of them sent the other.
     */
    @Transactional
    public UserBlock blockUser(UUID blockerUuid, UUID blockedUuid) {
        if (blockerUuid.equals(blockedUuid)) {
            throw new IllegalArgumentException("Cannot block yourself");
        }

        friendshipRepository.findFriendshipBetween(blockerUuid, blockedUuid)
                .ifPresent(friendshipRepository::delete);
        groupInviteRepository.deletePendingBetween(blockerUuid, blockedUuid);

        return userBlockRepository.findByBlockerUuidAndBlockedUuid(blockerUuid, blockedUuid)
                .orElseGet(() -> {
                    UserBlock block = new UserBlock();
                    block.setBlockerUuid(blockerUuid);
                    block.setBlockedUuid(blockedUuid);
                    return userBlockRepository.save(block);
                });
    }

    @Transactional
    public boolean unblockUser(UUID blockerUuid, UUID blockedUuid) {
        Optional<UserBlock> existing =
                userBlockRepository.findByBlockerUuidAndBlockedUuid(blockerUuid, blockedUuid);
        if (existing.isEmpty()) {
            return false;
        }
        userBlockRepository.delete(existing.get());
        return true;
    }

    public Page<BlockedUserDTO> listBlocked(UUID blockerUuid, Pageable pageable) {
        return userBlockRepository.findByBlockerUuid(blockerUuid, pageable).map(this::toDTO);
    }

    public long countBlocked(UUID blockerUuid) {
        return userBlockRepository.countByBlockerUuid(blockerUuid);
    }

    /**
     * Users whose content should be hidden from {@code userUuid} — both the
     * users they blocked and the users who blocked them.
     */
    public List<UUID> getHiddenUserIds(UUID userUuid) {
        if (userUuid == null) {
            return List.of();
        }
        return userBlockRepository.findHiddenUserIds(userUuid);
    }

    public Set<UUID> getHiddenUserIdsAsSet(UUID userUuid) {
        return Set.copyOf(getHiddenUserIds(userUuid));
    }

    public boolean hasBlocked(UUID blockerUuid, UUID blockedUuid) {
        return userBlockRepository.existsByBlockerUuidAndBlockedUuid(blockerUuid, blockedUuid);
    }

    public boolean isBlockedEitherWay(UUID userA, UUID userB) {
        return userBlockRepository.existsByBlockerUuidAndBlockedUuid(userA, userB)
                || userBlockRepository.existsByBlockerUuidAndBlockedUuid(userB, userA);
    }

    public BlockedUserDTO toDTO(UserBlock block) {
        return new BlockedUserDTO(block.getId(), block.getBlockedUuid(), block.getCreatedAt());
    }
}
