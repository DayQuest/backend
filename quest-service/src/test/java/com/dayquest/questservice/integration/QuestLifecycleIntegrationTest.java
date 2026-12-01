package com.dayquest.questservice.integration;

import com.dayquest.questservice.dto.CreateQuestDTO;
import com.dayquest.questservice.dto.QuestDTO;
import com.dayquest.questservice.repositories.QuestRepository;
import com.dayquest.questservice.services.QuestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class QuestLifecycleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuestRepository questRepository;

    @Autowired
    private QuestService questService;

    @Test
    void seedMigrationProvidesAnActivePool() {
        assertThat(questRepository.countActiveQuests()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void seededQuestsAreGermanFirstWithEnglishTranslations() {
        List<com.dayquest.questservice.models.Quest> seeded = questRepository.findAll().stream()
                .filter(q -> q.getCreatorUuid() == null && "DayQuest".equals(q.getCreatorUsername()))
                .toList();

        assertThat(seeded).hasSize(3);
        // Every seeded quest got a German primary text and kept its English one.
        assertThat(seeded).allSatisfy(q -> {
            assertThat(q.getTitleEn()).isNotBlank();
            assertThat(q.getDescriptionEn()).isNotBlank();
            assertThat(q.getTitle()).isNotEqualTo(q.getTitleEn());
        });
        assertThat(seeded).anySatisfy(q -> {
            assertThat(q.getTitle()).isEqualTo("Kauf nur eine einzige Traube");
            assertThat(q.getTitleEn()).isEqualTo("Buy just one grape");
        });
    }

    @Test
    void newUserGetsADailyQuestFromTheSeededPool() throws Exception {
        MvcResult started = mockMvc.perform(get("/quests/daily")
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(request().asyncStarted())
                .andReturn();

        MvcResult done = mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andReturn();

        QuestDTO daily = objectMapper.readValue(done.getResponse().getContentAsString(), QuestDTO.class);
        assertThat(daily.getUuid()).isNotNull();
        assertThat(daily.isActive()).isTrue();
    }

    @Test
    void concurrentFirstLoadsAgreeOnOneQuest() {
        UUID userId = UUID.randomUUID();

        List<CompletableFuture<UUID>> loads = IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.supplyAsync(
                        () -> questService.getDailyQuestForUser(userId).join().getUuid()))
                .toList();

        Set<UUID> results = new HashSet<>();
        loads.forEach(f -> results.add(f.join()));
        assertThat(results).hasSize(1);
    }

    @Test
    void suggestionIsPendingUntilAnAdminApprovesIt() throws Exception {
        UUID creator = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        CreateQuestDTO dto = new CreateQuestDTO("Moderation flow quest",
                "A suggestion that must be approved before anyone draws it.");

        MvcResult created = mockMvc.perform(asyncDispatch(mockMvc.perform(post("/quests")
                                .header("X-User-Id", creator.toString())
                                .header("X-Username", "suggester")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                        .andReturn()))
                .andExpect(status().isCreated())
                .andReturn();
        UUID questId = objectMapper.readValue(created.getResponse().getContentAsString(), QuestDTO.class).getUuid();

        // Not an admin: forbidden
        mockMvc.perform(post("/quests/" + questId + "/approve")
                        .header("X-User-Id", creator.toString())
                        .header("X-User-Roles", "ROLE_USER"))
                .andExpect(status().isForbidden());

        // Shows up in the admin pending list
        String pending = mockMvc.perform(get("/quests/pending")
                        .header("X-User-Id", admin.toString())
                        .header("X-User-Roles", "ROLE_USER,ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(pending).contains(questId.toString());

        // Approve: becomes active and leaves the pending list
        mockMvc.perform(post("/quests/" + questId + "/approve")
                        .header("X-User-Id", admin.toString())
                        .header("X-User-Roles", "ROLE_ADMIN"))
                .andExpect(status().isOk());
        assertThat(questRepository.findByUuidAndDeletedFalse(questId)).get()
                .matches(q -> q.isActive());

        // Reject: soft-deleted
        mockMvc.perform(post("/quests/" + questId + "/reject")
                        .header("X-User-Id", admin.toString())
                        .header("X-User-Roles", "ROLE_ADMIN"))
                .andExpect(status().isOk());
        assertThat(questRepository.findByUuidAndDeletedFalse(questId)).isEmpty();
    }

    @Test
    void longDescriptionsUpToTheDtoLimitAreStored() throws Exception {
        CreateQuestDTO dto = new CreateQuestDTO("Long description quest", "x".repeat(1000));

        mockMvc.perform(asyncDispatch(mockMvc.perform(post("/quests")
                                .header("X-User-Id", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                        .andReturn()))
                .andExpect(status().isCreated());
    }
}
