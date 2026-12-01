package com.dayquest.userservice.controllers;

import com.dayquest.common.dto.AuthTokenResponse;
import com.dayquest.common.dto.LoginResponse;
import com.dayquest.common.dto.RefreshTokenRequest;
import com.dayquest.userservice.dto.LoginDTO;
import com.dayquest.userservice.dto.RegisterDTO;
import com.dayquest.userservice.enums.Punishments;
import com.dayquest.userservice.enums.TwoFactorMethod;
import com.dayquest.userservice.exceptions.InvalidBetaKeyException;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.services.AuthService;
import com.dayquest.userservice.services.LoginAttemptService;
import com.dayquest.userservice.services.TwoFactorService;
import com.dayquest.userservice.services.UserServiceJwtService;
import com.dayquest.userservice.services.UserSessionService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthController Unit Tests")
class AuthControllerTest {

    @Mock
    private AuthService authService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private BCryptPasswordEncoder passwordEncoder;

    @Mock
    private UserServiceJwtService jwtService;

    @Mock
    private TwoFactorService twoFactorService;

    @Mock
    private HttpServletRequest httpServletRequest;

    @InjectMocks
    private AuthController authController;

    private User testUser;
    private AuthTokenResponse tokenResponse;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setUuid(UUID.randomUUID());
        testUser.setUsername("testuser");
        testUser.setEmail("test@example.com");
        testUser.setPassword("encoded_password");
        testUser.setEnabled(true);
        testUser.setPunishment(Punishments.NONE);
        testUser.setAuthorities(List.of("ROLE_USER"));

        tokenResponse = new AuthTokenResponse("access_token", "refresh_token", 900000L);
    }

    @Test
    @DisplayName("Should login successfully with valid credentials")
    void shouldLoginSuccessfully() {
        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password123");

        when(userRepository.findByUsername("testuser")).thenReturn(testUser);
        when(passwordEncoder.matches("password123", "encoded_password")).thenReturn(true);
        when(jwtService.generateTokenPair(any(User.class))).thenReturn(tokenResponse);

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().isSuccess());
        assertEquals("access_token", response.getBody().getTokens().getAccessToken());
    }

    @Test
    @DisplayName("Should return 404 when user not found")
    void shouldReturn404WhenUserNotFound() {
        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("unknown");
        loginDTO.setPassword("password");

        when(userRepository.findByUsername("unknown")).thenReturn(null);

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals("User not found", response.getBody().getMessage());
    }

    @Test
    @DisplayName("Should return 403 when user is banned")
    void shouldReturn403WhenUserIsBanned() {
        testUser.setPunishment(Punishments.BANNED);

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password");

        when(userRepository.findByUsername("testuser")).thenReturn(testUser);

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals("User has been banned", response.getBody().getMessage());
    }

    @Test
    @DisplayName("Should return 401 when password is invalid")
    void shouldReturn401WhenPasswordInvalid() {
        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("wrongpassword");

        when(userRepository.findByUsername("testuser")).thenReturn(testUser);
        when(passwordEncoder.matches("wrongpassword", "encoded_password")).thenReturn(false);

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals("Invalid password", response.getBody().getMessage());
    }

    @Test
    @DisplayName("Should return 401 when user is not verified")
    void shouldReturn401WhenUserNotVerified() {
        testUser.setEnabled(false);

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password123");

        when(userRepository.findByUsername("testuser")).thenReturn(testUser);
        when(passwordEncoder.matches("password123", "encoded_password")).thenReturn(true);

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertFalse(response.getBody().isSuccess());
        assertEquals("User not verified", response.getBody().getMessage());
    }

    @Test
    @DisplayName("Should refresh tokens successfully")
    void shouldRefreshTokensSuccessfully() {
        RefreshTokenRequest request = new RefreshTokenRequest("valid_refresh_token");
        AuthTokenResponse newTokens = new AuthTokenResponse("new_access", "new_refresh", 900000L);

        when(jwtService.refreshTokens("valid_refresh_token")).thenReturn(newTokens);

        ResponseEntity<?> response = authController.refreshToken(request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        AuthTokenResponse body = (AuthTokenResponse) response.getBody();
        assertEquals("new_access", body.getAccessToken());
        assertEquals("new_refresh", body.getRefreshToken());
    }

    @Test
    @DisplayName("Should return 401 when refresh token is invalid")
    void shouldReturn401WhenRefreshTokenInvalid() {
        RefreshTokenRequest request = new RefreshTokenRequest("invalid_token");

        when(jwtService.refreshTokens("invalid_token")).thenThrow(new RuntimeException("Invalid token"));

        ResponseEntity<?> response = authController.refreshToken(request);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    @DisplayName("Should register successfully")
    void shouldRegisterSuccessfully() {
        RegisterDTO registerDTO = new RegisterDTO();
        registerDTO.setUsername("newuser");
        registerDTO.setEmail("new@example.com");
        registerDTO.setPassword("password123");

        ResponseEntity<String> response = authController.register(registerDTO, httpServletRequest);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Registered Successfully", response.getBody());
    }

    @Test
    @DisplayName("Should logout successfully")
    void shouldLogoutSuccessfully() {
        ResponseEntity<String> response = authController.logout("Bearer some_token");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Logged out successfully", response.getBody());
    }

    @Test
    @DisplayName("Should return 406 when beta key is invalid")
    void shouldReturn406WhenBetaKeyInvalid() {
        RegisterDTO registerDTO = new RegisterDTO();
        registerDTO.setUsername("newuser");
        registerDTO.setEmail("new@example.com");
        registerDTO.setPassword("password123");
        registerDTO.setBetaKey("BAD-KEY");

        doThrow(new InvalidBetaKeyException("Invalid beta key"))
                .when(authService).register(anyString(), anyString(), anyString(), anyString(), any(), any(), any());

        ResponseEntity<String> response = authController.register(registerDTO, httpServletRequest);

        assertEquals(HttpStatus.NOT_ACCEPTABLE, response.getStatusCode());
        assertEquals("Invalid beta key", response.getBody());
    }

    @Test
    @DisplayName("Should expose current terms version")
    void shouldExposeCurrentTermsVersion() {
        when(authService.getCurrentTermsVersion()).thenReturn("2026-11-30");
        when(authService.isTermsRequired()).thenReturn(true);

        ResponseEntity<Map<String, Object>> response = authController.currentTerms();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("2026-11-30", response.getBody().get("version"));
        assertEquals(true, response.getBody().get("required"));
    }

    @Test
    @DisplayName("Should report re-acceptance requirement for a signed-in user")
    void shouldReportTermsStatus() {
        UUID userId = testUser.getUuid();
        when(userRepository.findById(userId)).thenReturn(java.util.Optional.of(testUser));
        when(authService.getCurrentTermsVersion()).thenReturn("2026-11-30");
        when(authService.requiresTermsAcceptance(testUser)).thenReturn(true);

        ResponseEntity<?> response = authController.termsStatus(userId);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertNotNull(body);
        assertEquals(true, body.get("requiresAcceptance"));
        assertEquals("", body.get("acceptedVersion"));
    }

    @Test
    @DisplayName("Should accept terms for a signed-in user")
    void shouldAcceptTerms() {
        UUID userId = testUser.getUuid();
        when(userRepository.findById(userId)).thenReturn(java.util.Optional.of(testUser));
        when(authService.getCurrentTermsVersion()).thenReturn("2026-11-30");

        ResponseEntity<?> response = authController.acceptTerms(
                userId, Map.of("version", "2026-11-30"), httpServletRequest);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertNotNull(body);
        assertEquals(true, body.get("accepted"));
        verify(authService).acceptTerms(testUser, "2026-11-30", null);
    }

    @Test
    @DisplayName("Should return 2FA challenge without JWT tokens when 2FA is enabled")
    void shouldReturn2FAChallengeWhenEnabled() {
        testUser.setTwoFactorEnabled(true);
        testUser.setTwoFactorMethod(TwoFactorMethod.TOTP);

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password123");

        when(userRepository.findByUsername("testuser")).thenReturn(testUser);
        when(passwordEncoder.matches("password123", "encoded_password")).thenReturn(true);
        when(twoFactorService.createLoginChallenge(testUser)).thenReturn("challenge-token-abc");

        ResponseEntity<LoginResponse> response = authController.login(loginDTO);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().isSuccess());
        assertTrue(response.getBody().isRequiresTwoFactor());
        assertEquals("TOTP", response.getBody().getTwoFactorMethod());
        assertEquals("challenge-token-abc", response.getBody().getChallengeToken());
        assertNull(response.getBody().getTokens());
        verify(jwtService, never()).generateTokenPair(any());
    }

    @Test
    @DisplayName("Should return 429 with Retry-After when account is locked out")
    void shouldReturn429WhenLockedOut() {
        UserSessionService sessionSvc = org.mockito.Mockito.mock(UserSessionService.class);
        LoginAttemptService attemptSvc = org.mockito.Mockito.mock(LoginAttemptService.class);
        AuthController controllerWithSecurity = new AuthController(
                authService, userRepository, passwordEncoder, jwtService, twoFactorService, sessionSvc, attemptSvc);

        // Lockout is per username + client IP, so a stranger can't lock the owner out.
        when(httpServletRequest.getRemoteAddr()).thenReturn("203.0.113.7");
        when(attemptSvc.getLockoutRemainingSeconds("testuser|203.0.113.7")).thenReturn(180L);

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password123");

        ResponseEntity<LoginResponse> response = controllerWithSecurity.login(loginDTO, httpServletRequest);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        assertEquals("180", response.getHeaders().getFirst("Retry-After"));
        verify(userRepository, never()).findByUsername(anyString());
    }

    @Test
    @DisplayName("A lockout from one IP does not block the same username from another IP")
    void lockoutIsPerIp() {
        UserSessionService sessionSvc = org.mockito.Mockito.mock(UserSessionService.class);
        LoginAttemptService attemptSvc = new LoginAttemptService();
        AuthController controllerWithSecurity = new AuthController(
                authService, userRepository, passwordEncoder, jwtService, twoFactorService, sessionSvc, attemptSvc);
        for (int i = 0; i < 5; i++) {
            attemptSvc.recordFailedAttempt("testuser|198.51.100.66");
        }
        when(httpServletRequest.getRemoteAddr()).thenReturn("203.0.113.7");
        when(userRepository.findByUsername("testuser")).thenReturn(null);

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("testuser");
        loginDTO.setPassword("password123");

        ResponseEntity<LoginResponse> response = controllerWithSecurity.login(loginDTO, httpServletRequest);

        assertNotEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
    }

    @Test
    @DisplayName("Should delegate session list and revoke-all endpoints")
    void shouldManageSessions() {
        UserSessionService sessionSvc = org.mockito.Mockito.mock(UserSessionService.class);
        LoginAttemptService attemptSvc = org.mockito.Mockito.mock(LoginAttemptService.class);
        AuthController controllerWithSecurity = new AuthController(
                authService, userRepository, passwordEncoder, jwtService, twoFactorService, sessionSvc, attemptSvc);

        UUID userId = testUser.getUuid();
        UUID sid = UUID.randomUUID();
        when(jwtService.extractSessionId("tok")).thenReturn(sid);
        when(sessionSvc.listActiveSessions(userId, sid)).thenReturn(List.of());
        when(sessionSvc.revokeAllSessions(userId, sid)).thenReturn(2);

        ResponseEntity<?> listRes = controllerWithSecurity.listSessions(userId.toString(), "Bearer tok");
        assertEquals(HttpStatus.OK, listRes.getStatusCode());

        ResponseEntity<?> revokeAllRes = controllerWithSecurity.revokeAllSessions(true, userId.toString(), "Bearer tok");
        assertEquals(HttpStatus.OK, revokeAllRes.getStatusCode());
        assertEquals(2, ((Map<?, ?>) revokeAllRes.getBody()).get("revokedCount"));
    }
}

