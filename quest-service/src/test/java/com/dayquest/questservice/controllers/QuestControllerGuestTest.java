package com.dayquest.questservice.controllers;

import com.dayquest.questservice.dto.QuestDTO;
import com.dayquest.questservice.models.Quest;
import com.dayquest.questservice.repositories.QuestRepository;
import com.dayquest.questservice.services.QuestService;
import com.dayquest.questservice.services.RatingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuestController Guest Read Tests")
class QuestControllerGuestTest {

    @Mock
    private QuestService questService;

    @Mock
    private QuestRepository questRepository;

    @Mock
    private RatingService ratingService;

    @InjectMocks
    private QuestController questController;

    @Test
    @DisplayName("Should return quests for guest when X-User-Id is null")
    void shouldGetQuestsForGuestWithoutUserId() {
        Quest quest = new Quest();
        quest.setUuid(UUID.randomUUID());
        quest.setTitle("Take a walk");
        quest.setDescription("Walk 15 minutes");

        when(questRepository.findByDeletedFalse(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(quest)));

        ResponseEntity<List<QuestDTO>> response = questController
                .getQuests(null, 0, 10, "createdAt", Sort.Direction.DESC)
                .join();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(1, response.getBody().size());
        assertFalse(response.getBody().get(0).isLiked());
        assertFalse(response.getBody().get(0).isDisliked());
        verifyNoInteractions(ratingService);
    }

    @Test
    @DisplayName("Should return single quest for guest when X-User-Id is null")
    void shouldGetSingleQuestForGuestWithoutUserId() {
        UUID questId = UUID.randomUUID();
        Quest quest = new Quest();
        quest.setUuid(questId);
        quest.setTitle("Drink water");

        when(questRepository.findByUuidAndDeletedFalse(questId)).thenReturn(Optional.of(quest));

        ResponseEntity<QuestDTO> response = questController.getQuest(questId, null).join();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(questId, response.getBody().getUuid());
        verifyNoInteractions(ratingService);
    }
}
