package com.dayquest.userservice.dto;

import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorMethod;

import java.time.LocalDateTime;
import java.util.UUID;

public class ModerationStatusDTO {

    private UUID uuid;
    private String username;
    private Punishments punishment;
    private String adminComment;
    private LocalDateTime updatedAt;
    private UUID updatedBy;
    private boolean banned;
    private boolean twoFactorEnabled;
    private TwoFactorMethod twoFactorMethod;

    public ModerationStatusDTO() {
    }

    public ModerationStatusDTO(UUID uuid, String username, Punishments punishment,
                               String adminComment, LocalDateTime updatedAt,
                               UUID updatedBy, boolean banned) {
        this(uuid, username, punishment, adminComment, updatedAt, updatedBy, banned, false, TwoFactorMethod.NONE);
    }

    public ModerationStatusDTO(UUID uuid, String username, Punishments punishment,
                               String adminComment, LocalDateTime updatedAt,
                               UUID updatedBy, boolean banned,
                               boolean twoFactorEnabled, TwoFactorMethod twoFactorMethod) {
        this.uuid = uuid;
        this.username = username;
        this.punishment = punishment;
        this.adminComment = adminComment;
        this.updatedAt = updatedAt;
        this.updatedBy = updatedBy;
        this.banned = banned;
        this.twoFactorEnabled = twoFactorEnabled;
        this.twoFactorMethod = twoFactorMethod;
    }

    public UUID getUuid() {
        return uuid;
    }

    public void setUuid(UUID uuid) {
        this.uuid = uuid;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public Punishments getPunishment() {
        return punishment;
    }

    public void setPunishment(Punishments punishment) {
        this.punishment = punishment;
    }

    public String getAdminComment() {
        return adminComment;
    }

    public void setAdminComment(String adminComment) {
        this.adminComment = adminComment;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(UUID updatedBy) {
        this.updatedBy = updatedBy;
    }

    public boolean isBanned() {
        return banned;
    }

    public void setBanned(boolean banned) {
        this.banned = banned;
    }

    public boolean isTwoFactorEnabled() {
        return twoFactorEnabled;
    }

    public void setTwoFactorEnabled(boolean twoFactorEnabled) {
        this.twoFactorEnabled = twoFactorEnabled;
    }

    public TwoFactorMethod getTwoFactorMethod() {
        return twoFactorMethod;
    }

    public void setTwoFactorMethod(TwoFactorMethod twoFactorMethod) {
        this.twoFactorMethod = twoFactorMethod;
    }
}
