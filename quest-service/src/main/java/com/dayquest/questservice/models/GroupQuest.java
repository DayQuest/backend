package com.dayquest.questservice.models;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** A quest in a friend group's private pool. */
@Entity
@Table(name = "group_quest")
@lombok.Getter
@lombok.Setter
@lombok.NoArgsConstructor
public class GroupQuest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID uuid;

    @Column(nullable = false)
    private UUID groupUuid;

    @Column(nullable = false)
    private UUID creatorUuid;

    private String creatorUsername;

    @Column(nullable = false)
    private String title;

    @Column(length = 1000)
    private String description;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private boolean deleted = false;

    private LocalDateTime deletedAt;
}
