package com.dayquest.questservice.services;

import com.dayquest.questservice.models.DailyQuestAssignment;
import com.dayquest.questservice.models.Quest;
import com.dayquest.questservice.repositories.DailyQuestAssignmentRepository;
import com.dayquest.questservice.repositories.QuestRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class QuestService {

    private static final Logger logger = LoggerFactory.getLogger(QuestService.class);

    /** Fallback when no Clock bean is wired (plain Mockito tests). */
    static final Clock DEFAULT_CLOCK = Clock.system(ZoneId.of("Europe/Berlin"));

    /** Daily quests are drawn from at most this many of the best-scored active quests. */
    private static final int DAILY_POOL_LIMIT = 100;

    @Autowired
    private QuestRepository questRepository;

    @Autowired
    private DailyQuestAssignmentRepository dailyQuestAssignmentRepository;

    /** Decides what "today" is; see QuestTimeConfig (dayquest.timezone). */
    @Autowired(required = false)
    private Clock questClock;

    /** Outcome of a reroll: either a new quest, no rerolls left, or nothing else to pick. */
    public record RerollOutcome(Quest quest, boolean noRerollsLeft) {
        public static RerollOutcome rerolled(Quest quest) { return new RerollOutcome(quest, false); }
        public static RerollOutcome exhausted() { return new RerollOutcome(null, true); }
        public static RerollOutcome nothingElse() { return new RerollOutcome(null, false); }
    }

    LocalDate today() {
        return LocalDate.now(questClock != null ? questClock : DEFAULT_CLOCK);
    }

    /**
     * Create a new quest suggestion. Suggestions start inactive: they show up in
     * the vote list but are only handed out as daily quests after an admin
     * approves them (see approveQuest).
     */
    @Async
    @Transactional
    @CacheEvict(value = {"quests", "topQuests"}, allEntries = true)
    public CompletableFuture<Quest> createQuest(String title, String description, UUID creatorId, String creatorUsername) {
        return CompletableFuture.supplyAsync(() -> {
            if (title == null || description == null || title.isBlank() || description.isBlank()) {
                logger.warn("Invalid quest creation attempt: title or description is blank");
                return null;
            }

            Quest quest = new Quest();
            quest.setTitle(title.trim());
            quest.setDescription(description.trim());
            quest.setCreatorUuid(creatorId);
            quest.setCreatorUsername(creatorUsername);

            questRepository.save(quest);
            logger.info("Quest suggested: {} by user {}", quest.getUuid(), creatorId);
            return quest;
        });
    }

    /**
     * Get top 30% of quests by score using efficient pagination.
     */
    @Async
    @Cacheable(value = "topQuests", unless = "#result == null")
    public CompletableFuture<List<Quest>> getTop30PercentQuests() {
        return CompletableFuture.supplyAsync(() -> {
            long totalCount = questRepository.countActiveQuests();
            if (totalCount == 0) {
                logger.debug("No active quests found");
                return List.of();
            }
            int topCount = Math.max(1, (int) Math.ceil(totalCount * 0.3));
            int limit = Math.min(topCount, 100);
            logger.debug("Fetching top {} quests from {} total", limit, totalCount);
            return questRepository.findTopQuestsByScore(PageRequest.of(0, limit)).getContent();
        });
    }

    /**
     * Get a random quest from the better-scored half of the active pool.
     */
    @Async
    public CompletableFuture<Quest> getRandomQuest() {
        return CompletableFuture.supplyAsync(() -> pickRandomQuest(null));
    }

    /**
     * Picks a random active quest from the better-scored half of the pool,
     * never {@code exclude}. Returns null only when no other active quest exists.
     */
    Quest pickRandomQuest(UUID exclude) {
        long totalCount = questRepository.countActiveQuests();
        if (totalCount == 0) {
            return null;
        }
        int topCount = Math.max(1, (int) Math.ceil(totalCount * 0.5));
        // Ask for one extra so excluding the current quest never empties a pool of one-plus.
        int limit = Math.min(topCount + 1, DAILY_POOL_LIMIT);

        List<Quest> candidates = questRepository.findTopQuestsByScore(PageRequest.of(0, limit))
                .getContent().stream()
                .filter(q -> exclude == null || !q.getUuid().equals(exclude))
                .toList();

        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    /**
     * Get today's quest for the user, assigning one on first call.
     */
    @Async
    public CompletableFuture<Quest> getDailyQuestForUser(UUID userId) {
        return CompletableFuture.supplyAsync(() -> resolveDailyQuest(userId));
    }

    /**
     * Not transactional on purpose: each repository call commits on its own, so
     * a concurrent first load surfaces as a unique-key violation on insert,
     * which we resolve by reading the winner's assignment.
     */
    Quest resolveDailyQuest(UUID userId) {
        LocalDate today = today();

        Optional<DailyQuestAssignment> existing =
                dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today);
        if (existing.isPresent()) {
            return questForAssignment(existing.get());
        }

        Quest randomQuest = pickRandomQuest(null);
        if (randomQuest == null) {
            logger.warn("No active quests available for daily assignment to user {}", userId);
            return null;
        }

        DailyQuestAssignment assignment = DailyQuestAssignment.builder()
                .userId(userId)
                .questId(randomQuest.getUuid())
                .assignedDate(today)
                .build();
        try {
            dailyQuestAssignmentRepository.saveAndFlush(assignment);
        } catch (DataIntegrityViolationException raced) {
            // Another request assigned today's quest first; use theirs.
            logger.debug("Concurrent daily assignment for user {}, reusing the stored one", userId);
            return dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today)
                    .map(this::questForAssignment)
                    .orElse(null);
        }

        logger.info("Assigned daily quest {} to user {}", randomQuest.getUuid(), userId);
        return randomQuest;
    }

    /**
     * The quest behind an assignment. If it was deleted or deactivated since
     * (e.g. a moderator removed it), the user gets a replacement for free
     * instead of an empty day.
     */
    private Quest questForAssignment(DailyQuestAssignment assignment) {
        Optional<Quest> quest = questRepository.findByUuidAndDeletedFalse(assignment.getQuestId())
                .filter(Quest::isActive);
        if (quest.isPresent()) {
            return quest.get();
        }

        Quest replacement = pickRandomQuest(assignment.getQuestId());
        if (replacement == null) {
            return null;
        }
        assignment.setQuestId(replacement.getUuid());
        dailyQuestAssignmentRepository.save(assignment);
        logger.info("Replaced removed daily quest for user {} with {}", assignment.getUserId(), replacement.getUuid());
        return replacement;
    }

    /**
     * Reroll today's quest if the user has rerolls left.
     */
    @Async
    public CompletableFuture<RerollOutcome> rerollDailyQuest(UUID userId) {
        return CompletableFuture.supplyAsync(() -> {
            LocalDate today = today();

            Optional<DailyQuestAssignment> existing =
                    dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today);
            if (existing.isEmpty()) {
                Quest first = resolveDailyQuest(userId);
                return first != null ? RerollOutcome.rerolled(first) : RerollOutcome.nothingElse();
            }

            DailyQuestAssignment assignment = existing.get();
            if (!assignment.canReroll()) {
                return RerollOutcome.exhausted();
            }

            Quest newQuest = pickRandomQuest(assignment.getQuestId());
            if (newQuest == null) {
                logger.info("No other quest available for reroll for user {}", userId);
                return RerollOutcome.nothingElse();
            }

            // Atomic check-and-increment: two parallel rerolls can't both spend the last one.
            int updated = dailyQuestAssignmentRepository.rerollTo(assignment.getId(), newQuest.getUuid());
            if (updated == 0) {
                return RerollOutcome.exhausted();
            }

            logger.info("User {} rerolled daily quest to {}", userId, newQuest.getUuid());
            return RerollOutcome.rerolled(newQuest);
        });
    }

    /**
     * Get remaining rerolls for a user's daily quest
     */
    @Async
    public CompletableFuture<Map<String, Integer>> getRemainingRerolls(UUID userId) {
        return CompletableFuture.supplyAsync(() -> {
            Optional<DailyQuestAssignment> assignment =
                    dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today());

            if (assignment.isEmpty()) {
                return Map.of("rerollsUsed", 0, "rerollsRemaining", 3, "maxRerolls", 3);
            }

            DailyQuestAssignment dailyQuest = assignment.get();
            int used = dailyQuest.getRerollsUsed();
            int max = dailyQuest.getMaxRerolls();
            return Map.of("rerollsUsed", used, "rerollsRemaining", Math.max(0, max - used), "maxRerolls", max);
        });
    }

    /**
     * Mark daily quest as completed
     */
    @Async
    public CompletableFuture<Boolean> completeDailyQuest(UUID userId) {
        return CompletableFuture.supplyAsync(() -> {
            Optional<DailyQuestAssignment> assignment =
                    dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today());

            if (assignment.isEmpty()) {
                return false;
            }

            DailyQuestAssignment dailyQuest = assignment.get();
            if (dailyQuest.isCompleted()) {
                return true;
            }

            dailyQuest.setCompleted(true);
            dailyQuest.setCompletedAt(LocalDateTime.now(questClock != null ? questClock : DEFAULT_CLOCK));
            dailyQuestAssignmentRepository.save(dailyQuest);

            logger.info("User {} completed daily quest {}", userId, dailyQuest.getQuestId());
            return true;
        });
    }

    /**
     * Marks today's quest done when a video for exactly that quest is uploaded.
     * Videos for any other quest (an old one, or one rerolled away) change nothing.
     */
    public boolean completeDailyQuestForVideo(UUID userId, UUID questUuid) {
        if (userId == null || questUuid == null) {
            return false;
        }
        Optional<DailyQuestAssignment> assignment =
                dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today());
        if (assignment.isEmpty() || !questUuid.equals(assignment.get().getQuestId())) {
            return false;
        }
        DailyQuestAssignment dailyQuest = assignment.get();
        if (!dailyQuest.isCompleted()) {
            dailyQuest.setCompleted(true);
            dailyQuest.setCompletedAt(LocalDateTime.now(questClock != null ? questClock : DEFAULT_CLOCK));
            dailyQuestAssignmentRepository.save(dailyQuest);
            logger.info("User {} completed daily quest {}", userId, questUuid);
        }
        return true;
    }

    public boolean isDailyQuestCompleted(UUID userId) {
        return dailyQuestAssignmentRepository.findByUserIdAndAssignedDate(userId, today())
                .map(DailyQuestAssignment::isCompleted)
                .orElse(false);
    }

    // ---- Moderation: suggestions become daily quests only after approval ----

    /** Suggestions waiting for review, oldest first. */
    public List<Quest> getPendingQuests(int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.ASC, "createdAt"));
        Page<Quest> pending = questRepository.findByActiveFalseAndDeletedFalse(pageRequest);
        return pending.getContent();
    }

    /** Makes a suggestion eligible as a daily quest. Empty if missing or deleted. */
    @Transactional
    @CacheEvict(value = {"quests", "quest", "topQuests"}, allEntries = true)
    public Optional<Quest> approveQuest(UUID questId, UUID moderatorId) {
        Optional<Quest> quest = questRepository.findByUuidAndDeletedFalse(questId);
        quest.ifPresent(q -> {
            q.setActive(true);
            questRepository.save(q);
            logger.info("Quest {} approved by moderator {}", questId, moderatorId);
        });
        return quest;
    }

    /** Rejects a suggestion (or pulls a live quest) by soft-deleting it. */
    @Transactional
    @CacheEvict(value = {"quests", "quest", "topQuests"}, allEntries = true)
    public boolean rejectQuest(UUID questId, UUID moderatorId) {
        boolean removed = questRepository.softDelete(questId) > 0;
        if (removed) {
            logger.info("Quest {} rejected/removed by moderator {}", questId, moderatorId);
        }
        return removed;
    }

    /**
     * Increment video count for a quest
     */
    @Transactional
    @CacheEvict(value = {"quest", "quests"}, allEntries = true)
    public void incrementVideoCount(UUID questId) {
        questRepository.incrementVideoCount(questId);
    }

    /**
     * Decrement video count for a quest
     */
    @Transactional
    @CacheEvict(value = {"quest", "quests"}, allEntries = true)
    public void decrementVideoCount(UUID questId) {
        questRepository.decrementVideoCount(questId);
    }

    /**
     * Delete a quest (soft delete). Only the creator may delete their own quest;
     * admins use rejectQuest.
     */
    @Transactional
    @CacheEvict(value = {"quests", "quest", "topQuests"}, allEntries = true)
    public boolean deleteQuest(UUID questId, UUID userId) {
        Optional<Quest> questOpt = questRepository.findByUuidAndDeletedFalse(questId);

        if (questOpt.isEmpty()) {
            return false;
        }

        Quest quest = questOpt.get();
        if (quest.getCreatorUuid() == null || !quest.getCreatorUuid().equals(userId)) {
            throw new RuntimeException("Only creator can delete quest");
        }

        questRepository.softDelete(questId);
        logger.info("Quest {} deleted by user {}", questId, userId);
        return true;
    }
}
