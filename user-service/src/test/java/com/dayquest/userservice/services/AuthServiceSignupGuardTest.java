package com.dayquest.userservice.services;

import com.dayquest.common.exception.UserAlreadyExistsException;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthService signup guards")
class AuthServiceSignupGuardTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RabbitTemplate rabbitTemplate;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository);
        ReflectionTestUtils.setField(authService, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(authService, "rabbitTemplate", rabbitTemplate);
        ReflectionTestUtils.setField(authService, "termsRequired", false);
        lenient().when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("encoded");
        lenient().when(userRepository.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("Username taken in another case (or by an unverified account) is rejected")
    void usernameIsCaseInsensitive() {
        when(userRepository.existsByUsernameIgnoreCase("Luca")).thenReturn(true);

        assertThrows(UserAlreadyExistsException.class,
                () -> authService.register("Luca", "a@example.com", "password123"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("No cap configured: registration goes through without counting")
    void noCapByDefault() {
        authService.register("newuser", "new@example.com", "password123");

        verify(userRepository).save(any(User.class));
        verify(userRepository, never()).countByCreatedAtGreaterThanEqual(any());
    }

    @Test
    @DisplayName("Daily cap reached: registration refused, nothing saved")
    void capReached() {
        authService.setMaxSignupsPerDay(50);
        when(userRepository.countByCreatedAtGreaterThanEqual(any(LocalDateTime.class))).thenReturn(50L);

        assertThrows(AuthService.SignupsClosedException.class,
                () -> authService.register("newuser", "new@example.com", "password123"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Under the cap: registration goes through, counted from today's start")
    void underCap() {
        authService.setMaxSignupsPerDay(50);
        when(userRepository.countByCreatedAtGreaterThanEqual(any(LocalDateTime.class))).thenReturn(49L);

        authService.register("newuser", "new@example.com", "password123");

        verify(userRepository).save(any(User.class));
        verify(userRepository).countByCreatedAtGreaterThanEqual(argThat(since ->
                !since.isAfter(LocalDateTime.now()) && since.isAfter(LocalDateTime.now().minusDays(1).minusHours(3))));
    }
}
