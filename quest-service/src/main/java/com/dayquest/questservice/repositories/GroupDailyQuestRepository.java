package com.dayquest.questservice.repositories;

import com.dayquest.questservice.models.GroupDailyQuest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GroupDailyQuestRepository extends JpaRepository<GroupDailyQuest, UUID> {

    Optional<GroupDailyQuest> findByGroupUuidAndAssignedDate(UUID groupUuid, LocalDate assignedDate);

    List<GroupDailyQuest> findByGroupUuidAndAssignedDateAfterOrderByAssignedDateDesc(UUID groupUuid, LocalDate after);
}
