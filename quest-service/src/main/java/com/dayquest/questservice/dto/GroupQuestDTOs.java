package com.dayquest.questservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public final class GroupQuestDTOs {

    private GroupQuestDTOs() {
    }

    public record CreateGroupQuestRequest(
            @NotBlank(message = "Title is required")
            @Size(min = 3, max = 100, message = "Title must be between 3 and 100 characters") String title,
            @Size(max = 1000, message = "Description must be at most 1000 characters") String description) {
    }

    public record GroupQuestDTO(
            UUID uuid,
            UUID groupUuid,
            UUID creatorUuid,
            String creatorUsername,
            String title,
            String description,
            LocalDateTime createdAt) {
    }

    /** A day's group quest; {@code date} is the quest day (Europe/Berlin by default). */
    public record GroupDailyQuestDTO(LocalDate date, GroupQuestDTO quest) {
    }
}
