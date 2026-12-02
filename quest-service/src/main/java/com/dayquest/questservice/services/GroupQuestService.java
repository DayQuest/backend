package com.dayquest.questservice.services;

import com.dayquest.questservice.dto.GroupQuestDTOs.GroupDailyQuestDTO;
import com.dayquest.questservice.dto.GroupQuestDTOs.GroupQuestDTO;
import com.dayquest.questservice.models.GroupDailyQuest;
import com.dayquest.questservice.models.GroupQuest;
import com.dayquest.questservice.repositories.GroupDailyQuestRepository;
import com.dayquest.questservice.repositories.GroupQuestRepository;
import com.dayquest.questservice.services.GroupMembershipClient.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A friend group's quest pool and its quest of the day.
 *
 * <p>Each day the group gets one quest from its pool, the same for every
 * member, assigned lazily on the first request of the day. Quests played in
 * the last {@value #NO_REPEAT_DAYS} days are skipped while others are left.
 * The day boundary is the same {@link Clock} the public daily quest uses.</p>
 */
@Service
public class GroupQuestService {

    static final int NO_REPEAT_DAYS = 7;
    static final int MAX_POOL_SIZE = 200;

    private static final Logger logger = LoggerFactory.getLogger(GroupQuestService.class);

    private final GroupQuestRepository questRepository;
    private final GroupDailyQuestRepository dailyRepository;
    private final GroupMembershipClient membership;
    private final Clock clock;
    private final Random random = new SecureRandom();

    public GroupQuestService(GroupQuestRepository questRepository,
                             GroupDailyQuestRepository dailyRepository,
                             GroupMembershipClient membership,
                             Clock questClock) {
        this.questRepository = questRepository;
        this.dailyRepository = dailyRepository;
        this.membership = membership;
        this.clock = questClock;
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    public List<GroupQuestDTO> getPool(UUID groupId, UUID userId) {
        membership.requireMember(groupId, userId);
        return questRepository.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId).stream()
                .map(GroupQuestService::toDTO)
                .toList();
    }

    public GroupQuestDTO addToPool(UUID groupId, UUID userId, String username, String title, String description) {
        membership.requireMember(groupId, userId);
        if (questRepository.countByGroupUuidAndDeletedFalse(groupId) >= MAX_POOL_SIZE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Quest pool is full");
        }
        GroupQuest quest = new GroupQuest();
        quest.setGroupUuid(groupId);
        quest.setCreatorUuid(userId);
        quest.setCreatorUsername(username);
        quest.setTitle(title.trim());
        quest.setDescription(description == null || description.isBlank() ? null : description.trim());
        GroupQuest saved = questRepository.save(quest);
        logger.info("User {} added quest {} to group {}", userId, saved.getUuid(), groupId);
        return toDTO(saved);
    }

    /** Creator or group owner may remove a pool quest. Today's quest is replaced on next read. */
    public void removeFromPool(UUID groupId, UUID userId, UUID questId) {
        Role role = membership.requireMember(groupId, userId);
        GroupQuest quest = questRepository.findByUuidAndGroupUuidAndDeletedFalse(questId, groupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quest not found"));
        if (role != Role.OWNER && !quest.getCreatorUuid().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the creator or the group owner can remove it");
        }
        quest.setDeleted(true);
        quest.setDeletedAt(LocalDateTime.now(clock));
        questRepository.save(quest);
    }

    /** Today's quest for the group, or empty when the pool is empty. */
    public Optional<GroupDailyQuestDTO> getToday(UUID groupId, UUID userId) {
        membership.requireMember(groupId, userId);
        LocalDate today = today();
        return resolveToday(groupId, today).map(q -> new GroupDailyQuestDTO(today, toDTO(q)));
    }

    public List<GroupDailyQuestDTO> getHistory(UUID groupId, UUID userId, int days) {
        membership.requireMember(groupId, userId);
        int span = Math.max(1, Math.min(days, 60));
        LocalDate since = today().minusDays(span);
        return dailyRepository.findByGroupUuidAndAssignedDateAfterOrderByAssignedDateDesc(groupId, since).stream()
                .flatMap(d -> questRepository.findById(d.getGroupQuestUuid())
                        .map(q -> new GroupDailyQuestDTO(d.getAssignedDate(), toDTO(q)))
                        .stream())
                .toList();
    }

    /**
     * Not transactional on purpose, same as {@code QuestService.resolveDailyQuest}:
     * a concurrent first load surfaces as a unique-key violation on insert,
     * and we then read the winner's pick.
     */
    Optional<GroupQuest> resolveToday(UUID groupId, LocalDate today) {
        Optional<GroupDailyQuest> existing = dailyRepository.findByGroupUuidAndAssignedDate(groupId, today);
        if (existing.isPresent()) {
            GroupDailyQuest daily = existing.get();
            Optional<GroupQuest> quest = questRepository.findByUuidAndGroupUuidAndDeletedFalse(
                    daily.getGroupQuestUuid(), groupId);
            if (quest.isPresent()) {
                return quest;
            }
            // Today's quest was removed from the pool: swap in another one for everyone.
            Optional<GroupQuest> replacement = pick(groupId, today);
            replacement.ifPresent(r -> {
                daily.setGroupQuestUuid(r.getUuid());
                dailyRepository.save(daily);
                logger.info("Replaced removed group quest for group {} with {}", groupId, r.getUuid());
            });
            return replacement;
        }

        Optional<GroupQuest> picked = pick(groupId, today);
        if (picked.isEmpty()) {
            return Optional.empty();
        }
        GroupDailyQuest daily = GroupDailyQuest.builder()
                .groupUuid(groupId)
                .groupQuestUuid(picked.get().getUuid())
                .assignedDate(today)
                .build();
        try {
            dailyRepository.saveAndFlush(daily);
        } catch (DataIntegrityViolationException raced) {
            logger.debug("Concurrent group quest assignment for group {}, reusing the stored one", groupId);
            return dailyRepository.findByGroupUuidAndAssignedDate(groupId, today)
                    .flatMap(d -> questRepository.findByUuidAndGroupUuidAndDeletedFalse(d.getGroupQuestUuid(), groupId));
        }
        logger.info("Assigned group quest {} to group {} for {}", picked.get().getUuid(), groupId, today);
        return picked;
    }

    private Optional<GroupQuest> pick(UUID groupId, LocalDate today) {
        List<GroupQuest> pool = questRepository.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId);
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> recent = dailyRepository
                .findByGroupUuidAndAssignedDateAfterOrderByAssignedDateDesc(groupId, today.minusDays(NO_REPEAT_DAYS + 1L))
                .stream()
                .filter(d -> d.getAssignedDate().isBefore(today))
                .map(GroupDailyQuest::getGroupQuestUuid)
                .collect(Collectors.toSet());
        List<GroupQuest> fresh = pool.stream().filter(q -> !recent.contains(q.getUuid())).toList();
        List<GroupQuest> candidates = fresh.isEmpty() ? pool : fresh;
        return Optional.of(candidates.get(random.nextInt(candidates.size())));
    }

    static GroupQuestDTO toDTO(GroupQuest q) {
        return new GroupQuestDTO(q.getUuid(), q.getGroupUuid(), q.getCreatorUuid(), q.getCreatorUsername(),
                q.getTitle(), q.getDescription(), q.getCreatedAt());
    }
}
