package com.dayquest.questservice.services;

import com.dayquest.questservice.models.DailyQuestAssignment;
import com.dayquest.questservice.models.Quest;
import com.dayquest.questservice.repositories.DailyQuestAssignmentRepository;
import com.dayquest.questservice.repositories.QuestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuestService daily quest")
class QuestDailyServiceTest {

    @Mock
    private QuestRepository questRepository;

    @Mock
    private DailyQuestAssignmentRepository assignments;

    @InjectMocks
    private QuestService questService;

    private final UUID userId = UUID.randomUUID();
    // 23:30 UTC on Dec 1 is already Dec 2 in Berlin.
    private final Clock lateEveningUtc =
            Clock.fixed(Instant.parse("2026-12-01T23:30:00Z"), ZoneId.of("Europe/Berlin"));
    private final LocalDate berlinToday = LocalDate.of(2026, 12, 2);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(questService, "questClock", lateEveningUtc);
    }

    private static Quest quest(boolean active) {
        Quest q = new Quest();
        q.setUuid(UUID.randomUUID());
        q.setTitle("Quest");
        q.setActive(active);
        return q;
    }

    private void pool(Quest... quests) {
        when(questRepository.countActiveQuests()).thenReturn((long) quests.length);
        when(questRepository.findTopQuestsByScore(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(quests)));
    }

    private DailyQuestAssignment assignment(UUID questId, int rerollsUsed) {
        return DailyQuestAssignment.builder()
                .id(UUID.randomUUID()).userId(userId).questId(questId)
                .assignedDate(berlinToday).rerollsUsed(rerollsUsed).build();
    }

    @Test
    @DisplayName("'Today' is the Berlin date, not the UTC date")
    void todayUsesBerlinTime() {
        assertEquals(berlinToday, questService.today());
    }

    @Test
    @DisplayName("First load assigns a quest for the Berlin date")
    void assignsOnFirstLoad() {
        Quest q = quest(true);
        pool(q);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.empty());

        assertSame(q, questService.resolveDailyQuest(userId));
        verify(assignments).saveAndFlush(argThat(a -> a.getAssignedDate().equals(berlinToday)
                && a.getQuestId().equals(q.getUuid())));
    }

    @Test
    @DisplayName("Concurrent first load reuses the winner's assignment instead of failing")
    void concurrentFirstLoadReusesWinner() {
        Quest ours = quest(true);
        Quest theirs = quest(true);
        pool(ours);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(assignment(theirs.getUuid(), 0)));
        when(assignments.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_daily_quest_user_date"));
        when(questRepository.findByUuidAndDeletedFalse(theirs.getUuid())).thenReturn(Optional.of(theirs));

        assertSame(theirs, questService.resolveDailyQuest(userId));
    }

    @Test
    @DisplayName("Empty pool returns null (controller answers 404), nothing saved")
    void emptyPool() {
        when(questRepository.countActiveQuests()).thenReturn(0L);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.empty());

        assertNull(questService.resolveDailyQuest(userId));
        verify(assignments, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A quest removed after assignment is replaced for free")
    void removedQuestIsReplaced() {
        UUID removedId = UUID.randomUUID();
        Quest replacement = quest(true);
        DailyQuestAssignment existing = assignment(removedId, 1);
        pool(replacement);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(existing));
        when(questRepository.findByUuidAndDeletedFalse(removedId)).thenReturn(Optional.empty());

        assertSame(replacement, questService.resolveDailyQuest(userId));
        assertEquals(replacement.getUuid(), existing.getQuestId());
        assertEquals(1, existing.getRerollsUsed(), "replacement must not cost a reroll");
        verify(assignments).save(existing);
    }

    @Test
    @DisplayName("Reroll never returns the current quest")
    void rerollExcludesCurrent() {
        Quest current = quest(true);
        Quest other = quest(true);
        DailyQuestAssignment existing = assignment(current.getUuid(), 0);
        pool(current, other);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(existing));
        when(assignments.rerollTo(existing.getId(), other.getUuid())).thenReturn(1);

        for (int i = 0; i < 20; i++) {
            QuestService.RerollOutcome outcome = questService.rerollDailyQuest(userId).join();
            assertSame(other, outcome.quest());
        }
    }

    @Test
    @DisplayName("No rerolls left is reported as exhausted")
    void rerollExhausted() {
        DailyQuestAssignment existing = assignment(UUID.randomUUID(), 3);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(existing));

        QuestService.RerollOutcome outcome = questService.rerollDailyQuest(userId).join();

        assertTrue(outcome.noRerollsLeft());
        verify(assignments, never()).rerollTo(any(), any());
    }

    @Test
    @DisplayName("Losing the atomic reroll race counts as exhausted")
    void rerollRaceLost() {
        Quest current = quest(true);
        Quest other = quest(true);
        DailyQuestAssignment existing = assignment(current.getUuid(), 2);
        pool(current, other);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(existing));
        when(assignments.rerollTo(eq(existing.getId()), any())).thenReturn(0);

        assertTrue(questService.rerollDailyQuest(userId).join().noRerollsLeft());
    }

    @Test
    @DisplayName("Only quest in the pool: reroll reports nothing else to pick")
    void rerollNothingElse() {
        Quest only = quest(true);
        DailyQuestAssignment existing = assignment(only.getUuid(), 0);
        pool(only);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(existing));

        QuestService.RerollOutcome outcome = questService.rerollDailyQuest(userId).join();

        assertNull(outcome.quest());
        assertFalse(outcome.noRerollsLeft());
    }

    @Test
    @DisplayName("A video for today's quest marks the daily quest completed")
    void videoForTodaysQuestCompletesIt() {
        UUID questId = UUID.randomUUID();
        DailyQuestAssignment today = assignment(questId, 0);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(today));

        assertTrue(questService.completeDailyQuestForVideo(userId, questId));

        assertTrue(today.isCompleted());
        assertNotNull(today.getCompletedAt());
        verify(assignments).save(today);
        assertTrue(questService.isDailyQuestCompleted(userId));
    }

    @Test
    @DisplayName("A video for a different quest leaves today's quest open")
    void videoForOtherQuestDoesNothing() {
        DailyQuestAssignment today = assignment(UUID.randomUUID(), 1);
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.of(today));

        assertFalse(questService.completeDailyQuestForVideo(userId, UUID.randomUUID()));

        assertFalse(today.isCompleted());
        verify(assignments, never()).save(any());
        assertFalse(questService.isDailyQuestCompleted(userId));
    }

    @Test
    @DisplayName("No assignment today means nothing to complete")
    void noAssignmentNothingToComplete() {
        when(assignments.findByUserIdAndAssignedDate(userId, berlinToday)).thenReturn(Optional.empty());

        assertFalse(questService.completeDailyQuestForVideo(userId, UUID.randomUUID()));
        assertFalse(questService.isDailyQuestCompleted(userId));
    }
}
