package com.dayquest.socialservice.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public class BlockedUserDTO {

    private UUID id;
    private UUID blockedUuid;
    private LocalDateTime createdAt;

    public BlockedUserDTO() {
    }

    public BlockedUserDTO(UUID id, UUID blockedUuid, LocalDateTime createdAt) {
        this.id = id;
        this.blockedUuid = blockedUuid;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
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
