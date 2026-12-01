package com.dayquest.userservice.controllers;

import com.dayquest.common.jwt.JwtService;
import com.dayquest.userservice.dto.ProfileDTO;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BadgeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.services.FollowService;
import com.dayquest.userservice.services.ProfilePictureService;
import com.dayquest.userservice.services.UserService;
import com.dayquest.userservice.utils.ImageUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserController Guest & Following IDs Tests")
class UserControllerGuestTest {

    @Mock private JwtService jwtService;
    @Mock private UserRepository userRepository;
    @Mock private BCryptPasswordEncoder passwordEncoder;
    @Mock private UserService userService;
    @Mock private ImageUtil imageUtil;
    @Mock private BadgeRepository badgeRepository;
    @Mock private FollowService followService;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private ProfilePictureService profilePictureService;

    @InjectMocks
    private UserController userController;

    @Test
    @DisplayName("Should return public profile for guest without Authorization or X-User-Id")
    void shouldReturnPublicProfileForGuest() {
        User alice = new User();
        alice.setUuid(UUID.randomUUID());
        alice.setUsername("alice");

        ProfileDTO profileDTO = new ProfileDTO("alice", "https://cdn/pfp.jpg", null, false, 12, false, List.of());

        when(userRepository.findByUsername("alice")).thenReturn(alice);
        when(userService.createProfileDTO(alice, null)).thenReturn(CompletableFuture.completedFuture(profileDTO));

        ResponseEntity<ProfileDTO> response = userController.getUserByUsername("alice", null, null).join();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("alice", response.getBody().getUsername());
        assertFalse(response.getBody().isFollowing());
    }

    @Test
    @DisplayName("Should return followed user UUIDs for internal following feed lookup")
    void shouldReturnFollowedUserIds() {
        UUID userId = UUID.randomUUID();
        UUID followedId = UUID.randomUUID();
        when(userRepository.existsById(userId)).thenReturn(true);
        when(followService.getFollowedUserIds(userId)).thenReturn(List.of(followedId));

        ResponseEntity<List<UUID>> response = userController.getFollowingIds(userId);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(List.of(followedId), response.getBody());
    }
}
