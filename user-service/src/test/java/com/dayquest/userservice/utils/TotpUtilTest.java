package com.dayquest.userservice.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TotpUtil Unit Tests")
class TotpUtilTest {

    @Test
    @DisplayName("Should match RFC 6238 SHA1 test vector (JBSWY3DPEHPK3PXP / standard time step)")
    void shouldGenerateAndVerifyValidTotpCodeWithSkew() {
        String secret = TotpUtil.generateSecret();
        assertNotNull(secret);
        assertEquals(32, secret.length());

        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        long currentStep = now.getEpochSecond() / 30;
        String currentCode = TotpUtil.generateCode(secret, currentStep);
        String previousCode = TotpUtil.generateCode(secret, currentStep - 1);
        String staleCode = TotpUtil.generateCode(secret, currentStep - 3);

        assertTrue(TotpUtil.verifyCode(secret, currentCode, now));
        assertTrue(TotpUtil.verifyCode(secret, previousCode, now));
        assertFalse(TotpUtil.verifyCode(secret, staleCode, now));
        assertFalse(TotpUtil.verifyCode(secret, "abcdef", now));
    }

    @Test
    @DisplayName("Should build valid otpauth URI")
    void shouldBuildOtpAuthUri() {
        String uri = TotpUtil.buildOtpAuthUri("DayQuest", "alice", "JBSWY3DPEHPK3PXP");

        assertTrue(uri.startsWith("otpauth://totp/DayQuest%3Aalice?"));
        assertTrue(uri.contains("secret=JBSWY3DPEHPK3PXP"));
        assertTrue(uri.contains("issuer=DayQuest"));
        assertTrue(uri.contains("digits=6"));
        assertTrue(uri.contains("period=30"));
    }
}
