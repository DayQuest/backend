package com.dayquest.userservice.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BetaKeyDTO {
    private UUID id;
    private String keyCode;
    private String label;
    private int maxUses;
    private int useCount;
    private int remainingUses;
    private boolean inUse;
    private boolean active;
    private LocalDateTime expiresAt;
    private LocalDateTime createdAt;
    private LocalDateTime revokedAt;
    private List<BetaKeyRedemptionDTO> redemptions;
}
