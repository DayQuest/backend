package com.dayquest.userservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateBetaKeyRequest {

    private String keyCode;

    private String label;

    @Min(value = 1, message = "maxUses must be at least 1")
    private Integer maxUses;

    @Min(value = 1, message = "count must be at least 1")
    @Max(value = 100, message = "count must be at most 100")
    private Integer count;

    private LocalDateTime expiresAt;
}
