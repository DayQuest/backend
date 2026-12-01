package com.dayquest.userservice.controllers;

import com.dayquest.common.dto.AuthTokenResponse;
import com.dayquest.common.dto.LoginResponse;
import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.*;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.services.TwoFactorService;
import com.dayquest.userservice.services.UserServiceJwtService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("TwoFactorController Unit Tests")
class TwoFactorControllerTest {

    @Mock
    private TwoFactorService twoFactorService;

    @Mock
    private UserServiceJwtService jwtService;

    @InjectMocks
    private TwoFactorController controller;

    @Test
    @DisplayName("Should require authentication for status/setup/enable")
    void shouldRequireAuthForProtected2FAEndpoints() {
        assertEquals(HttpStatus.UNAUTHORIZED, controller.getStatus(null, null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, controller.setup(null, null, new TwoFactorSetupRequest()).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED,
                controller.enable(null, null, new TwoFactorEnableRequest(TwoFactorMethod.TOTP, "123456")).getStatusCode());
    }

    @Test
    @DisplayName("Should return JWT tokens on valid /auth/2fa/verify and 401 on invalid code")
    void shouldVerifyLoginChallenge() {
        User user = new User();
        user.setUuid(UUID.randomUUID());
        user.setUsername("alice");
        AuthTokenResponse tokens = new AuthTokenResponse("access", "refresh", 900000L);

        when(twoFactorService.verifyLoginChallenge("tok", "123456")).thenReturn(user);
        when(jwtService.generateTokenPair(user)).thenReturn(tokens);

        ResponseEntity<LoginResponse> okRes = controller.verifyLogin(new TwoFactorVerifyRequest("tok", "123456"));
        assertEquals(HttpStatus.OK, okRes.getStatusCode());
        assertNotNull(okRes.getBody());
        assertTrue(okRes.getBody().isSuccess());
        assertEquals("access", okRes.getBody().getTokens().getAccessToken());

        when(twoFactorService.verifyLoginChallenge("tok", "000000"))
                .thenThrow(new InvalidRequestException("Invalid two-factor verification code"));
        ResponseEntity<LoginResponse> failRes = controller.verifyLogin(new TwoFactorVerifyRequest("tok", "000000"));
        assertEquals(HttpStatus.UNAUTHORIZED, failRes.getStatusCode());
        assertNotNull(failRes.getBody());
        assertFalse(failRes.getBody().isSuccess());
    }

    @Test
    @DisplayName("Should return recovery codes on /auth/2fa/enable")
    void shouldReturnRecoveryCodesOnEnable() {
        UUID userId = UUID.randomUUID();
        TwoFactorEnableResponse resBody = TwoFactorEnableResponse.builder()
                .enabled(true)
                .method(TwoFactorMethod.TOTP)
                .recoveryCodes(List.of("AAAA-BBBB"))
                .build();
        when(twoFactorService.enable(userId, TwoFactorMethod.TOTP, "123456")).thenReturn(resBody);

        ResponseEntity<?> response = controller.enable(
                userId.toString(),
                null,
                new TwoFactorEnableRequest(TwoFactorMethod.TOTP, "123456"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(resBody, response.getBody());
    }
}
