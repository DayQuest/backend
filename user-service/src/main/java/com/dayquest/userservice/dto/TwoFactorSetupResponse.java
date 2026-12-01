package com.dayquest.userservice.dto;

import com.dayquest.userservice.enums.TwoFactorMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TwoFactorSetupResponse {
    private TwoFactorMethod method;
    private String secretKey;
    private String otpauthUrl;
    private String message;
}
