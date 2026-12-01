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
public class TwoFactorStatusResponse {
    private boolean enabled;
    private TwoFactorMethod method;
    private long remainingRecoveryCodes;
}
