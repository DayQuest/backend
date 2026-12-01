package com.dayquest.questservice.dto;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuestDTO {
    private UUID uuid;
    private UUID creatorUuid;
    private String creatorUsername;
    private String title;
    private String description;
    /** English translation, or null; the app shows it when its language is English. */
    private String titleEn;
    private String descriptionEn;
    private int likes;
    private int dislikes;
    private int score;
    private int videoCount;
    private LocalDateTime createdAt;
    private boolean liked;
    private boolean disliked;
    /** false = community suggestion awaiting review; true = can be drawn as a daily quest. */
    private boolean active;
    /** Only set on GET /quests/daily: true once today's quest video is uploaded. */
    private boolean completedToday;
}
