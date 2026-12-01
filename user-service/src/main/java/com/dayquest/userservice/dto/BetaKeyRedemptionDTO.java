package com.dayquest.userservice.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BetaKeyRedemptionDTO {
    private UUID id;
    private UUID userId;
    private String username;
    private LocalDateTime redeemedAt;
}
