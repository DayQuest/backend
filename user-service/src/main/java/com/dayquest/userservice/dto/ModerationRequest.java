package com.dayquest.userservice.dto;

import com.dayquest.userservice.enums.Punishments;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class ModerationRequest {

    @NotNull(message = "Punishment is required")
    private Punishments punishment;

    @Size(max = 255, message = "Moderator comment must be at most 255 characters")
    private String comment;

    public Punishments getPunishment() {
        return punishment;
    }

    public void setPunishment(Punishments punishment) {
        this.punishment = punishment;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }
}
