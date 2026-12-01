package com.dayquest.userservice.dto;

import com.dayquest.userservice.enums.TwoFactorMethod;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TwoFactorEnableRequest {
    private TwoFactorMethod method;

    @NotBlank(message = "Verification code is required")
    private String code;
}
