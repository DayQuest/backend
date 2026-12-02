package com.dayquest.socialservice.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A small, invite-only group of friends. Members share a quest pool and a
 * daily group quest (quest-service) and a private video feed (video-service).
 */
@Entity
@Table(name = "friend_groups")
@Getter
@Setter
public class FriendGroup {

    public static final int MAX_MEMBERS = 20;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Version
    private Long version;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 300)
    private String description;

    @Column(nullable = false)
    private UUID ownerUuid;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
