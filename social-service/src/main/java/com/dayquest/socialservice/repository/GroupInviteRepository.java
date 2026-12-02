package com.dayquest.socialservice.repository;

import com.dayquest.socialservice.model.GroupInvite;
import com.dayquest.socialservice.model.GroupInviteStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupInviteRepository extends JpaRepository<GroupInvite, UUID> {

    Optional<GroupInvite> findByGroupIdAndInviteeUuid(UUID groupId, UUID inviteeUuid);

    List<GroupInvite> findByInviteeUuidAndStatusOrderByCreatedAtDesc(UUID inviteeUuid, GroupInviteStatus status);

    List<GroupInvite> findByGroupIdAndStatus(UUID groupId, GroupInviteStatus status);

    long countByGroupIdAndStatus(UUID groupId, GroupInviteStatus status);

    @Modifying
    @Query("DELETE FROM GroupInvite i WHERE i.inviterUuid = :userUuid OR i.inviteeUuid = :userUuid")
    int deleteAllForUser(@Param("userUuid") UUID userUuid);

    /** Pending invites one of the two users sent the other (blocking cancels them). */
    @Modifying
    @Query("DELETE FROM GroupInvite i WHERE i.status = 'PENDING' AND "
            + "((i.inviterUuid = :a AND i.inviteeUuid = :b) OR (i.inviterUuid = :b AND i.inviteeUuid = :a))")
    int deletePendingBetween(@Param("a") UUID a, @Param("b") UUID b);
}
