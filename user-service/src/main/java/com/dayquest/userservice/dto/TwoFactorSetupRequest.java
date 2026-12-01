package com.dayquest.userservice.dto;

import com.dayquest.userservice.enums.TwoFactorMethod;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TwoFactorSetupRequest {
    private TwoFactorMethod method = TwoFactorMethod.TOTP;
}
