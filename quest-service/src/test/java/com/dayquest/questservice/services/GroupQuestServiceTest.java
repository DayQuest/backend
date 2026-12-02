package com.dayquest.questservice.services;

import com.dayquest.questservice.dto.GroupQuestDTOs.GroupDailyQuestDTO;
import com.dayquest.questservice.models.GroupDailyQuest;
import com.dayquest.questservice.models.GroupQuest;
import com.dayquest.questservice.repositories.GroupDailyQuestRepository;
import com.dayquest.questservice.repositories.GroupQuestRepository;
import com.dayquest.questservice.services.GroupMembershipClient.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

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
@DisplayName("GroupQuestService")
class GroupQuestServiceTest {

    @Mock
    private GroupQuestRepository quests;
    @Mock
    private GroupDailyQuestRepository daily;
    @Mock
    private GroupMembershipClient membership;

    private GroupQuestService service;

    private final UUID groupId = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    // 23:30 UTC on Dec 1 is already Dec 2 in Berlin, the same boundary as the public quest.
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T23:30:00Z"), ZoneId.of("Europe/Berlin"));
    private final LocalDate today = LocalDate.of(2026, 12, 2);

    @BeforeEach
    void setUp() {
        service = new GroupQuestService(quests, daily, membership, clock);
    }

    private GroupQuest quest(UUID creator) {
        GroupQuest q = new GroupQuest();
        q.setUuid(UUID.randomUUID());
        q.setGroupUuid(groupId);
        q.setCreatorUuid(creator);
        q.setTitle("Quest");
        return q;
    }

    private GroupDailyQuest assignment(UUID questId, LocalDate date) {
        return GroupDailyQuest.builder().groupUuid(groupId).groupQuestUuid(questId).assignedDate(date).build();
    }

    @Test
    @DisplayName("Non-members get 404 and nothing is assigned")
    void nonMemberRejected() {
        when(membership.requireMember(groupId, alice))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));

        assertThrows(ResponseStatusException.class, () -> service.getToday(groupId, alice));
        verifyNoInteractions(daily);
    }

    @Test
    @DisplayName("Every member gets the same quest on the same day")
    void sameQuestForEveryone() {
        GroupQuest q = quest(alice);
        when(membership.requireMember(eq(groupId), any())).thenReturn(Role.MEMBER);
        when(daily.findByGroupUuidAndAssignedDate(groupId, today))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(assignment(q.getUuid(), today)));
        when(quests.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId)).thenReturn(List.of(q));
        when(quests.findByUuidAndGroupUuidAndDeletedFalse(q.getUuid(), groupId)).thenReturn(Optional.of(q));

        GroupDailyQuestDTO forAlice = service.getToday(groupId, alice).orElseThrow();
        GroupDailyQuestDTO forBob = service.getToday(groupId, bob).orElseThrow();

        assertEquals(today, forAlice.date());
        assertEquals(forAlice.quest().uuid(), forBob.quest().uuid());
        verify(daily, times(1)).saveAndFlush(any());
    }

    @Test
    @DisplayName("An empty pool yields no quest")
    void emptyPool() {
        when(membership.requireMember(groupId, alice)).thenReturn(Role.MEMBER);
        when(daily.findByGroupUuidAndAssignedDate(groupId, today)).thenReturn(Optional.empty());
        when(quests.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId)).thenReturn(List.of());

        assertTrue(service.getToday(groupId, alice).isEmpty());
        verify(daily, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A concurrent first load reuses the winner's quest")
    void concurrentFirstLoad() {
        GroupQuest mine = quest(alice);
        GroupQuest winners = quest(bob);
        when(membership.requireMember(groupId, alice)).thenReturn(Role.MEMBER);
        when(daily.findByGroupUuidAndAssignedDate(groupId, today))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(assignment(winners.getUuid(), today)));
        when(quests.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId)).thenReturn(List.of(mine));
        when(daily.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));
        when(quests.findByUuidAndGroupUuidAndDeletedFalse(winners.getUuid(), groupId)).thenReturn(Optional.of(winners));

        assertEquals(winners.getUuid(), service.getToday(groupId, alice).orElseThrow().quest().uuid());
    }

    @Test
    @DisplayName("Quests played this week are skipped while others are left")
    void avoidsRecentRepeats() {
        GroupQuest played = quest(alice);
        GroupQuest fresh = quest(bob);
        when(membership.requireMember(groupId, alice)).thenReturn(Role.MEMBER);
        when(daily.findByGroupUuidAndAssignedDate(groupId, today)).thenReturn(Optional.empty());
        when(quests.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId)).thenReturn(List.of(played, fresh));
        when(daily.findByGroupUuidAndAssignedDateAfterOrderByAssignedDateDesc(eq(groupId), any()))
                .thenReturn(List.of(assignment(played.getUuid(), today.minusDays(1))));

        for (int i = 0; i < 20; i++) {
            assertEquals(fresh.getUuid(), service.getToday(groupId, alice).orElseThrow().quest().uuid());
        }
    }

    @Test
    @DisplayName("If today's quest was removed, everyone gets a replacement")
    void removedQuestIsReplaced() {
        GroupQuest removed = quest(alice);
        GroupQuest other = quest(bob);
        GroupDailyQuest todays = assignment(removed.getUuid(), today);
        when(membership.requireMember(groupId, alice)).thenReturn(Role.MEMBER);
        when(daily.findByGroupUuidAndAssignedDate(groupId, today)).thenReturn(Optional.of(todays));
        when(quests.findByUuidAndGroupUuidAndDeletedFalse(removed.getUuid(), groupId)).thenReturn(Optional.empty());
        when(quests.findByGroupUuidAndDeletedFalseOrderByCreatedAtDesc(groupId)).thenReturn(List.of(other));

        assertEquals(other.getUuid(), service.getToday(groupId, alice).orElseThrow().quest().uuid());
        assertEquals(other.getUuid(), todays.getGroupQuestUuid());
        verify(daily).save(todays);
    }

    @Test
    @DisplayName("Any member can add to the pool")
    void memberAddsQuest() {
        when(membership.requireMember(groupId, bob)).thenReturn(Role.MEMBER);
        when(quests.save(any(GroupQuest.class))).thenAnswer(inv -> inv.getArgument(0));

        service.addToPool(groupId, bob, "bob", "  Sing in public ", "");

        ArgumentCaptor<GroupQuest> saved = ArgumentCaptor.forClass(GroupQuest.class);
        verify(quests).save(saved.capture());
        assertEquals("Sing in public", saved.getValue().getTitle());
        assertNull(saved.getValue().getDescription());
        assertEquals(groupId, saved.getValue().getGroupUuid());
    }

    @Test
    @DisplayName("A member cannot remove someone else's quest, the owner can")
    void removeRights() {
        GroupQuest alicesQuest = quest(alice);
        when(quests.findByUuidAndGroupUuidAndDeletedFalse(alicesQuest.getUuid(), groupId))
                .thenReturn(Optional.of(alicesQuest));

        when(membership.requireMember(groupId, bob)).thenReturn(Role.MEMBER);
        assertThrows(ResponseStatusException.class,
                () -> service.removeFromPool(groupId, bob, alicesQuest.getUuid()));
        assertFalse(alicesQuest.isDeleted());

        when(membership.requireMember(groupId, bob)).thenReturn(Role.OWNER);
        service.removeFromPool(groupId, bob, alicesQuest.getUuid());
        assertTrue(alicesQuest.isDeleted());
    }
}
