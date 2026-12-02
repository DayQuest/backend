package com.dayquest.questservice.models;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Which pool quest a group plays on a given day; the same for every member. */
@Entity
@Table(name = "group_daily_quest",
    uniqueConstraints = @UniqueConstraint(name = "uk_group_daily_quest_group_date",
        columnNames = {"groupUuid", "assignedDate"}))
@lombok.Getter
@lombok.Setter
@lombok.NoArgsConstructor
@lombok.AllArgsConstructor
@lombok.Builder
public class GroupDailyQuest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID groupUuid;

    @Column(nullable = false)
    private UUID groupQuestUuid;

    @Column(nullable = false)
    private LocalDate assignedDate;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
