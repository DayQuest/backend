package com.dayquest.socialservice.repository;

import com.dayquest.socialservice.model.FriendGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface FriendGroupRepository extends JpaRepository<FriendGroup, UUID> {

    @Query("SELECT g FROM FriendGroup g WHERE g.id IN "
            + "(SELECT m.groupId FROM GroupMember m WHERE m.userUuid = :userUuid) ORDER BY g.createdAt DESC")
    List<FriendGroup> findGroupsOfUser(@Param("userUuid") UUID userUuid);
}
