package com.dayquest.questservice.repositories;

import com.dayquest.questservice.models.GroupQuest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupQuestRepository extends JpaRepository<GroupQuest, UUID> {

    List<GroupQuest> findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(UUID groupUuid);

    Optional<GroupQuest> findByUuidAndGroupUuidAndDeletedFalse(UUID uuid, UUID groupUuid);

    long countByGroupUuidAndDeletedFalse(UUID groupUuid);
}
