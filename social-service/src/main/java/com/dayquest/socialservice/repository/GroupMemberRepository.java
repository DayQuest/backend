package com.dayquest.socialservice.repository;

import com.dayquest.socialservice.model.GroupMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {

    Optional<GroupMember> findByGroupIdAndUserUuid(UUID groupId, UUID userUuid);

    boolean existsByGroupIdAndUserUuid(UUID groupId, UUID userUuid);

    List<GroupMember> findByGroupIdOrderByJoinedAtAsc(UUID groupId);

    List<GroupMember> findByUserUuid(UUID userUuid);

    long countByGroupId(UUID groupId);
}
