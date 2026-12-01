package com.dayquest.socialservice.model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A directional block: {@code blockerUuid} no longer wants to see or interact
 * with {@code blockedUuid}. Content visibility checks use both directions so a
 * blocked user cannot keep following or commenting on the blocker's content.
 */
@Entity
@Table(name = "user_blocks",
    uniqueConstraints = @UniqueConstraint(columnNames = {"blockerUuid", "blockedUuid"}),
    indexes = {
        @Index(name = "idx_user_blocks_blocker", columnList = "blockerUuid"),
        @Index(name = "idx_user_blocks_blocked", columnList = "blockedUuid"),
        @Index(name = "idx_user_blocks_created", columnList = "createdAt DESC")
    })
public class UserBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Version
    private Long version;

    @Column(nullable = false)
    private UUID blockerUuid;

    @Column(nullable = false)
    private UUID blockedUuid;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getBlockerUuid() {
        return blockerUuid;
    }

    public void setBlockerUuid(UUID blockerUuid) {
        this.blockerUuid = blockerUuid;
    }

    public UUID getBlockedUuid() {
        return blockedUuid;
    }

    public void setBlockedUuid(UUID blockedUuid) {
        this.blockedUuid = blockedUuid;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
