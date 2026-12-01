package com.dayquest.userservice.controllers;

import com.dayquest.common.dto.UuidDTO;
import com.dayquest.common.events.UserDeletedEvent;
import com.dayquest.common.jwt.JwtService;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.userservice.dto.*;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BadgeRepository;
import com.dayquest.userservice.repositories.UserRepository;
import com.dayquest.userservice.services.FollowService;
import com.dayquest.userservice.services.ModerationService;
import com.dayquest.userservice.services.ProfilePictureService;
import com.dayquest.userservice.services.TwoFactorService;
import com.dayquest.userservice.services.UserDataExportService;
import com.dayquest.userservice.services.UserService;
import com.dayquest.userservice.services.UserSessionService;
import com.dayquest.userservice.utils.ImageUtil;
import org.springframework.beans.factory.annotation.Autowired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/users")
@Validated
@Tag(name = "Users", description = "User profile management, follows, profile pictures, and badge assignments")
public class UserController {

    private static final Logger logger = LoggerFactory.getLogger(UserController.class);
    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final UserService userService;
    private final ImageUtil imageUtil;
    private final BadgeRepository badgeRepository;
    private final FollowService followService;
    private final RabbitTemplate rabbitTemplate;
    private final ProfilePictureService profilePictureService;
    private final ModerationService moderationService;
    private final UserSessionService userSessionService;
    private final TwoFactorService twoFactorService;
    private final UserDataExportService userDataExportService;

    public UserController(JwtService jwtService, UserRepository userRepository, BCryptPasswordEncoder passwordEncoder,
                          UserService userService, ImageUtil imageUtil, BadgeRepository badgeRepository,
                          FollowService followService, RabbitTemplate rabbitTemplate,
                          ProfilePictureService profilePictureService, ModerationService moderationService) {
        this(jwtService, userRepository, passwordEncoder, userService, imageUtil, badgeRepository,
                followService, rabbitTemplate, profilePictureService, moderationService, null, null, null);
    }

    @Autowired
    public UserController(JwtService jwtService, UserRepository userRepository, BCryptPasswordEncoder passwordEncoder,
                          UserService userService, ImageUtil imageUtil, BadgeRepository badgeRepository,
                          FollowService followService, RabbitTemplate rabbitTemplate,
                          ProfilePictureService profilePictureService, ModerationService moderationService,
                          UserSessionService userSessionService, TwoFactorService twoFactorService,
                          UserDataExportService userDataExportService) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userService = userService;
        this.imageUtil = imageUtil;
        this.badgeRepository = badgeRepository;
        this.followService = followService;
        this.rabbitTemplate = rabbitTemplate;
        this.profilePictureService = profilePictureService;
        this.moderationService = moderationService;
        this.userSessionService = userSessionService;
        this.twoFactorService = twoFactorService;
        this.userDataExportService = userDataExportService;
    }

    @DeleteMapping({"", "/"})
    @Async
    @Operation(summary = "Delete account", description = "Permanently deletes the authenticated user's account. Requires current password confirmation. Publishes a UserDeletedEvent to remove data across services.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Account deleted successfully"),
            @ApiResponse(responseCode = "401", description = "Invalid credentials")
    })
    public CompletableFuture<ResponseEntity<?>> deleteUser(@RequestHeader("Authorization") String token, @RequestBody PasswordDTO passwordDTO) {
        String tokenWithoutBearer = token.substring(7);
        UUID userId = jwtService.extractUserId(tokenWithoutBearer);
        User user = userRepository.findById(userId).orElse(null);
        if (user == null || !passwordEncoder.matches(passwordDTO.getPassword(), user.getPassword())) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid credentials"));
        }

        String username = user.getUsername();
        UserDeletedEvent event = new UserDeletedEvent(userId, username);
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConstants.USER_EXCHANGE,
                    RabbitMQConstants.USER_DELETED_ROUTING_KEY,
                    event
            );
            logger.info("Published UserDeletedEvent for user: {} ({})", username, userId);
        } catch (Exception e) {
            logger.error("Failed to publish UserDeletedEvent for user: {} - {}", userId, e.getMessage());
        }

        if (profilePictureService != null && profilePictureService.isMinioAvailable()) {
            try {
                profilePictureService.deleteProfilePicture(userId).join();
            } catch (Exception e) {
                logger.warn("Failed to delete profile picture in MinIO for deleted user {}: {}", userId, e.getMessage());
            }
        }
        userRepository.delete(user);
        return CompletableFuture.completedFuture(ResponseEntity.ok("User deleted successfully"));
    }

    @GetMapping("/me/export")
    @Operation(summary = "Export authenticated user's personal data (GDPR)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "JSON export returned"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public ResponseEntity<?> exportMyData(
            @RequestHeader(value = "X-User-Id", required = false) UUID userIdHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        UUID userId = userIdHeader;
        if (userId == null && authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                userId = jwtService.extractUserId(authHeader.substring(7));
            } catch (Exception ignored) {
                userId = null;
            }
        }
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        if (userDataExportService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Data export service unavailable"));
        }
        return userDataExportService.exportUserData(userId)
                .<ResponseEntity<?>>map(data -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"dayquest-data-export.json\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(data))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "User not found")));
    }

    @GetMapping("/{uuid}")
    @Async
    @Operation(summary = "Get user by UUID", description = "Returns the full profile of the user with the given UUID, including follow status relative to the requester.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User profile returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<ProfileDTO>> getUserByUuid(
            @Parameter(description = "UUID of the user to retrieve", required = true) @PathVariable UUID uuid,
            @RequestHeader("Authorization") String token) {
        Optional<User> userWithVideos = userRepository.findById(uuid);
        if (userWithVideos.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body(null));
        }
        UUID requesterUUID = jwtService.extractUserId(token.substring(7));
        User requester = userRepository.findById(requesterUUID).orElse(null);
        ProfileDTO profileDTO = userService.createProfileDTO(userWithVideos.get(), requester).join();
        return CompletableFuture.completedFuture(ResponseEntity.ok(profileDTO));
    }

    @GetMapping("/profile/{username}")
    @Async
    @Transactional(readOnly = true)
    @Operation(summary = "Get user profile by username", description = "Returns the full profile of the user with the given username.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User profile returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<ProfileDTO>> getUserByUsername(
            @Parameter(description = "Username to look up", required = true) @PathVariable String username,
            @RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader(value = "X-User-Id", required = false) UUID userIdHeader) {
        User userWithVideos = userRepository.findByUsername(username);
        if (userWithVideos == null) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }
        UUID requesterId = userIdHeader;
        if (requesterId == null && token != null && token.startsWith("Bearer ")) {
            try {
                requesterId = jwtService.extractUserId(token.substring(7));
            } catch (Exception ignored) {
                requesterId = null;
            }
        }
        User requester = requesterId != null ? userRepository.findById(requesterId).orElse(null) : null;
        return CompletableFuture.completedFuture(ResponseEntity.ok(userService.createProfileDTO(userWithVideos, requester).join()));
    }

    @GetMapping("/search")
    @Async
    @Operation(summary = "Search users by username", description = "Searches for users whose username contains the given query string. Supports pagination.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Search results returned"),
            @ApiResponse(responseCode = "404", description = "No users found")
    })
    public CompletableFuture<ResponseEntity<Map<String, Object>>> searchUsers(
            @Parameter(description = "Search query (1–100 characters)", required = true)
            @RequestParam @Size(min = 1, max = 100, message = "Query must be between 1 and 100 characters") String query,
            @Parameter(description = "Page index (0-based)") @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Page size (1–100)") @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        Page<User> userPage = userRepository.findUsersByUsernameContainingIgnoreCase(query, PageRequest.of(page, size));
        List<ProfileDTO> profileDTOs = userPage.getContent().stream()
                .map(user -> userService.createProfileDTO(user, null).join())
                .collect(Collectors.toList());

        if (profileDTOs.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }

        Map<String, Object> response = new HashMap<>();
        response.put("users", profileDTOs);
        response.put("currentPage", userPage.getNumber());
        response.put("totalItems", userPage.getTotalElements());
        response.put("totalPages", userPage.getTotalPages());

        return CompletableFuture.completedFuture(ResponseEntity.ok(response));
    }

    @GetMapping("/{username}/uuid")
    @Async
    @Operation(summary = "Get UUID by username", description = "Returns the UUID of the user with the given username. Useful for service-to-service lookups.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "UUID returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<UUID>> getUuidByUsername(
            @Parameter(description = "Username to resolve", required = true) @PathVariable String username) {
        User user = userRepository.findByUsername(username);
        if (user == null) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }
        return CompletableFuture.completedFuture(ResponseEntity.ok(user.getUuid()));
    }

    @GetMapping("/profilepicture/{username}")
    @Async
    @Operation(summary = "Get profile picture", description = "Returns the profile picture of the user as a JPEG image. Falls back to a default image if none is set. This endpoint is public.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Profile picture returned (image/jpeg)"),
            @ApiResponse(responseCode = "500", description = "Error retrieving image")
    })
    public CompletableFuture<ResponseEntity<ByteArrayResource>> getDecodedImage(
            @Parameter(description = "Username of the profile picture owner", required = true) @PathVariable("username") String username) {
        try {
            User user = userRepository.findByUsername(username);
            byte[] imageBytes = null;

            if (user != null && profilePictureService.isMinioAvailable()) {
                imageBytes = profilePictureService.getProfilePicture(user.getUuid());
            }

            // Default picture if nothing found
            if (imageBytes == null) {
                ClassPathResource defaultPicture = new ClassPathResource("pfp.jpg");
                imageBytes = defaultPicture.getInputStream().readAllBytes();
            }

            ByteArrayResource resource = new ByteArrayResource(imageBytes);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.IMAGE_JPEG);
            headers.setCacheControl("public, max-age=86400"); // Cache for 1 day

            return CompletableFuture.completedFuture(ResponseEntity.ok()
                    .headers(headers)
                    .contentLength(imageBytes.length)
                    .body(resource));

        } catch (IOException | IllegalArgumentException e) {
            logger.error("Error retrieving profile picture for {}: {}", username, e.getMessage());
            return CompletableFuture.completedFuture(
                    ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                            .body(new ByteArrayResource(new byte[0])));
        }
    }

    @PutMapping("/email")
    @Async
    @Operation(summary = "Update email address", description = "Changes the authenticated user's email address. Requires current password confirmation.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Email updated successfully"),
            @ApiResponse(responseCode = "401", description = "Invalid password"),
            @ApiResponse(responseCode = "404", description = "User not found"),
            @ApiResponse(responseCode = "409", description = "Email already in use")
    })
    public CompletableFuture<ResponseEntity<?>> updateEmail(@RequestBody @Valid UpdateEmailDTO updateEmailDTO,
                                                            @RequestHeader("Authorization") String token) {
        Optional<User> userOptional = userRepository.findById(jwtService.extractUserId(token.substring(7)));
        if (userOptional.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body("User not found"));
        }
        User user = userOptional.get();
        if (!passwordEncoder.matches(updateEmailDTO.getPassword(), user.getPassword())) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid password"));
        }
        if (userRepository.findByEmailIgnoreCase(updateEmailDTO.getEmail()).isPresent()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.CONFLICT).body("Email already taken"));
        }
        user.setEmail(updateEmailDTO.getEmail());
        userRepository.save(user);
        return CompletableFuture.completedFuture(ResponseEntity.ok("Email updated successfully"));
    }

    @PutMapping("/password")
    @Async
    @Operation(summary = "Update password", description = "Changes the authenticated user's password. Requires the current password.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Password updated successfully"),
            @ApiResponse(responseCode = "401", description = "Invalid old password"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<String>> updatePassword(@RequestBody @Valid UpdatePasswordDTO updatePasswordDTO,
                                                                    @RequestHeader("Authorization") String token) {
        String rawToken = token.substring(7);
        Optional<User> userOptional = userRepository.findById(jwtService.extractUserId(rawToken));
        if (userOptional.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body("User not found"));
        }
        User user = userOptional.get();
        if (!passwordEncoder.matches(updatePasswordDTO.getOldPassword(), user.getPassword())) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid old password"));
        }
        user.setPassword(passwordEncoder.encode(updatePasswordDTO.getNewPassword()));
        userRepository.save(user);
        if (userSessionService != null) {
            userSessionService.revokeAllSessions(user.getUuid(), jwtService.extractSessionId(rawToken));
        }
        return CompletableFuture.completedFuture(ResponseEntity.ok("Password updated successfully"));
    }

    @PostMapping("/setprofilepicture")
    @Async
    @Operation(summary = "Upload profile picture", description = "Uploads and sets a new profile picture for the authenticated user. The image is compressed and stored in MinIO. Supported formats: JPEG, PNG.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Profile picture uploaded successfully"),
            @ApiResponse(responseCode = "400", description = "File is empty"),
            @ApiResponse(responseCode = "404", description = "User not found"),
            @ApiResponse(responseCode = "500", description = "Upload failed")
    })
    public CompletableFuture<ResponseEntity<String>> setProfilePicture(
            @Parameter(description = "Image file to upload (JPEG/PNG)", required = true) @RequestParam("file") MultipartFile file,
            @RequestHeader("Authorization") String token) {
        if (file.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.badRequest().body("File is empty"));
        }

        try {
            Optional<User> userOptional = userRepository.findById(jwtService.extractUserId(token.substring(7)));
            if (userOptional.isEmpty()) {
                return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body("User not found"));
            }
            User user = userOptional.get();
            byte[] fileBytes = imageUtil.compressImage(file).join();

            if (profilePictureService.isMinioAvailable()) {
                String url = profilePictureService.uploadProfilePicture(user.getUuid(), fileBytes).join();
                if (url != null) {
                    user.setProfilePictureUrl(url);
                    userRepository.save(user);
                    logger.info("Profile picture uploaded to MinIO for user: {}", user.getUsername());
                    return CompletableFuture.completedFuture(ResponseEntity.ok("Profile picture uploaded successfully"));
                }
            }
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Please try again later"));
        } catch (IOException e) {
            logger.error("Failed to process profile picture: {}", e.getMessage());
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to process the file"));
        }
    }

    @GetMapping("/rerolls")
    @Async
    public CompletableFuture<ResponseEntity<Integer>> getRerolls(@RequestHeader("Authorization") String token) {
        return CompletableFuture.supplyAsync(() -> {
            UUID userId = jwtService.extractUserId(token.substring(7));
            Optional<User> userOptional = userRepository.findById(userId);
            if (userOptional.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(0);
            }
            User user = userOptional.get();
            return user.getLastReroll() == null || user.getLastReroll().plusDays(1).isBefore(LocalDateTime.now())
                    ? ResponseEntity.ok(3) : ResponseEntity.ok(user.getLeftRerolls());
        });
    }

    @PutMapping("/{uuid}/punishment")
    @Async
    @Operation(summary = "Set a user's punishment (admin)",
            description = "Applies WARNING, SHADOWED, TEMP_BANNED, BANNED or NONE and records the moderator, timestamp and note.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Punishment updated"),
            @ApiResponse(responseCode = "400", description = "Cannot moderate yourself"),
            @ApiResponse(responseCode = "403", description = "Caller is not an admin"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<?>> updatePunishment(
            @Parameter(description = "UUID of the user to moderate", required = true) @PathVariable UUID uuid,
            @Valid @RequestBody ModerationRequest request,
            @RequestHeader("X-User-Id") UUID adminUuid,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!roles.contains("ROLE_ADMIN")) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required")));
        }
        if (uuid.equals(adminUuid)) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.badRequest().body(Map.of("error", "Cannot moderate your own account")));
        }
        return CompletableFuture.completedFuture(
                moderationService.updatePunishment(uuid, request.getPunishment(), request.getComment(), adminUuid)
                        .<ResponseEntity<?>>map(ResponseEntity::ok)
                        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                .body(Map.of("error", "User not found"))));
    }

    @GetMapping("/{uuid}/moderation")
    @Async
    @Operation(summary = "Get a user's moderation status (admin)")
    public CompletableFuture<ResponseEntity<?>> getModerationStatus(
            @PathVariable UUID uuid,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles) {
        if (!roles.contains("ROLE_ADMIN")) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required")));
        }
        return CompletableFuture.completedFuture(
                moderationService.getStatus(uuid)
                        .<ResponseEntity<?>>map(ResponseEntity::ok)
                        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                .body(Map.of("error", "User not found"))));
    }

    @PostMapping("/{uuid}/2fa/reset")
    @Async
    @Operation(summary = "Reset a user's 2FA (admin)", description = "Disables 2FA, clears recovery codes/challenges, revokes active sessions, and records an audit trail.")
    public CompletableFuture<ResponseEntity<?>> adminResetTwoFactor(
            @PathVariable UUID uuid,
            @RequestBody(required = false) Map<String, String> body,
            @RequestHeader(value = "X-User-Id", required = false) UUID adminUuidHeader,
            @RequestHeader(value = "X-User-Roles", defaultValue = "") String roles,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (!roles.contains("ROLE_ADMIN")) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required")));
        }
        UUID adminUuid = adminUuidHeader;
        if (adminUuid == null && authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                adminUuid = jwtService.extractUserId(authHeader.substring(7));
            } catch (Exception ignored) {
                adminUuid = null;
            }
        }
        if (twoFactorService == null) {
            return CompletableFuture.completedFuture(
                    ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "2FA service unavailable")));
        }
        String reason = body != null ? body.get("reason") : null;
        return CompletableFuture.completedFuture(
                twoFactorService.adminResetTwoFactor(uuid, adminUuid, reason)
                        .<ResponseEntity<?>>map(ResponseEntity::ok)
                        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                                .body(Map.of("error", "User not found"))));
    }

    // Admin endpoint — planned for migration to dedicated admin-service
    @PutMapping("/{uuid}/badge")
    @Async
    @Operation(summary = "Add badge to user (admin)", description = "Awards a badge to the specified user. Requires ROLE_ADMIN authority.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Badge added"),
            @ApiResponse(responseCode = "403", description = "Caller is not an admin"),
            @ApiResponse(responseCode = "404", description = "User or badge not found"),
            @ApiResponse(responseCode = "409", description = "User already has this badge")
    })
    public CompletableFuture<ResponseEntity<String>> addBadge(
            @Parameter(description = "UUID of the user to award the badge to", required = true) @PathVariable UUID uuid,
            @RequestBody UUID badgeId,
            @RequestHeader("Authorization") String token) {
        return CompletableFuture.supplyAsync(() -> {
            UUID userId = jwtService.extractUserId(token.substring(7));
            Optional<User> callerOptional = userRepository.findById(userId);
            if (callerOptional.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Caller user not found");
            }
            User caller = callerOptional.get();
            if (caller.getAuthorities().stream().noneMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"))) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("User is not an admin");
            }

            // Verify badge exists before adding
            if (!badgeRepository.existsById(badgeId)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Badge not found");
            }

            Optional<User> targetOptional = userRepository.findById(uuid);
            if (targetOptional.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Target user not found");
            }
            User userToAddBadge = targetOptional.get();

            if (userToAddBadge.getBadges().contains(badgeId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body("Badge already added");
            }
            userToAddBadge.getBadges().add(badgeId);
            userRepository.save(userToAddBadge);
            return ResponseEntity.ok("Badge added");
        });
    }

    @GetMapping("/{uuid}/badges")
    @Async
    @Operation(summary = "Get user badges", description = "Returns full badge details (id, name, description) for all badges awarded to the user.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Badge list returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<List<BadgeDTO>>> getBadges(
            @Parameter(description = "UUID of the user", required = true) @PathVariable UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            if (!userRepository.existsById(uuid)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).<List<BadgeDTO>>build();
            }
            List<UUID> badgeIds = badgeRepository.findBadgeIdsByUserId(uuid);
            List<BadgeDTO> badges = badgeRepository.findAllById(badgeIds).stream()
                    .map(badge -> new BadgeDTO(badge.getId(), badge.getName(), badge.getDescription()))
                    .collect(Collectors.toList());
            return ResponseEntity.ok(badges);
        });
    }

    @GetMapping("/{uuid}/followers")
    @Async
    @Operation(summary = "Get followers", description = "Returns a paginated list of users following the given user, with username and profile picture.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Follower list returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<List<FollowUserDTO>>> getFollowers(
            @Parameter(description = "UUID of the user", required = true) @PathVariable UUID uuid,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestHeader("Authorization") String token) {
        if (!userRepository.existsById(uuid)) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }
        List<FollowUserDTO> followers = followService.getFollowerPage(uuid, page, size).join();
        return CompletableFuture.completedFuture(ResponseEntity.ok(followers));
    }

    @GetMapping("/{uuid}/following")
    @Async
    @Operation(summary = "Get following", description = "Returns a paginated list of users that the given user is following, with username and profile picture.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Following list returned"),
            @ApiResponse(responseCode = "404", description = "User not found")
    })
    public CompletableFuture<ResponseEntity<List<FollowUserDTO>>> getFollowing(
            @Parameter(description = "UUID of the user", required = true) @PathVariable UUID uuid,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestHeader("Authorization") String token) {
        if (!userRepository.existsById(uuid)) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }
        List<FollowUserDTO> following = followService.getFollowedPage(uuid, page, size).join();
        return CompletableFuture.completedFuture(ResponseEntity.ok(following));
    }

    @GetMapping("/{uuid}/following/ids")
    @Operation(summary = "Get followed user UUIDs (internal)", description = "Returns all user UUIDs that the given user follows.")
    public ResponseEntity<List<UUID>> getFollowingIds(@PathVariable UUID uuid) {
        if (!userRepository.existsById(uuid)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(followService.getFollowedUserIds(uuid));
    }

    @PostMapping("/{uuid}/follow")
    @Async
    @Operation(summary = "Follow a user", description = "Follows the user with the given UUID. Cannot follow yourself or a user you already follow.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User followed"),
            @ApiResponse(responseCode = "404", description = "User not found"),
            @ApiResponse(responseCode = "409", description = "Already following this user"),
            @ApiResponse(responseCode = "422", description = "Cannot follow yourself")
    })
    public CompletableFuture<ResponseEntity<String>> followUser(
            @Parameter(description = "UUID of the user to follow", required = true) @PathVariable UUID uuid,
            @RequestHeader("Authorization") String token,
            @RequestBody(required = false) UuidDTO videoUuid) {
        UUID userId = jwtService.extractUserId(token.substring(7));
        Optional<User> userOptional = userRepository.findById(userId);
        User userToFollow = userRepository.findById(uuid).orElseThrow(() -> new RuntimeException("User not found"));
        if (userOptional.isEmpty()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body("User not found"));
        }
        User user = userOptional.get();
        if (uuid.equals(user.getUuid())) {
            return CompletableFuture.completedFuture(ResponseEntity.unprocessableEntity().body("Cannot follow yourself"));
        }
        if (followService.isFollowing(user.getUuid(), uuid).join()) {
            return CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.CONFLICT).body("User already followed"));
        }

        userToFollow.setFollowers(userToFollow.getFollowers() + 1);
        followService.followUser(token.substring(7), uuid).join();
        userRepository.save(userToFollow);

        return CompletableFuture.completedFuture(ResponseEntity.ok("User followed"));
    }

    @DeleteMapping("/{uuid}/follow")
    @Async
    @Operation(summary = "Unfollow a user", description = "Unfollows the user with the given UUID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "User unfollowed"),
            @ApiResponse(responseCode = "404", description = "User not found or not following")
    })
    public CompletableFuture<ResponseEntity<String>> unfollowUser(
            @Parameter(description = "UUID of the user to unfollow", required = true) @PathVariable UUID uuid,
            @RequestHeader("Authorization") String token) {
        return followService.unfollowUser(token.substring(7), uuid)
                .thenApply(response -> {
                    if (response.getStatusCode() == HttpStatus.OK) {
                        User userToUnfollow = userRepository.findById(uuid).orElseThrow(() -> new RuntimeException("User not found"));
                        userToUnfollow.setFollowers(userToUnfollow.getFollowers() - 1);
                        userRepository.save(userToUnfollow);
                    }
                    return response;
                });
    }

    @GetMapping("{username}/followersAsInt")
    @Async
    public CompletableFuture<ResponseEntity<Integer>> getFollowersAsInt(@PathVariable String username) {
        User user = userRepository.findByUsername(username);
        if (user == null) {
            return CompletableFuture.completedFuture(ResponseEntity.notFound().build());
        }
        return CompletableFuture.completedFuture(ResponseEntity.ok(user.getFollowers()));
    }

    @GetMapping("{uuid}/isFollowed")
    @Async
    public CompletableFuture<ResponseEntity<Boolean>> isFollowed(@PathVariable UUID uuid, @RequestHeader("Authorization") String token) {
        if (uuid == null) {
            return CompletableFuture.completedFuture(ResponseEntity.badRequest().body(false));
        }
        UUID username = jwtService.extractUserId(token.substring(7));
        Optional<User> user = userRepository.findById(username);
        return user.map(value -> followService.isFollowing(value.getUuid(), uuid).join()
                        ? CompletableFuture.completedFuture(ResponseEntity.ok(true))
                        : CompletableFuture.completedFuture(ResponseEntity.ok(false)))
                .orElseGet(() -> CompletableFuture.completedFuture(ResponseEntity.status(HttpStatus.NOT_FOUND).body(false)));
    }

    // Admin endpoint — planned for migration to dedicated admin-service
    @DeleteMapping("/{uuid}/badge")
    @Async
    @Operation(summary = "Remove badge from user (admin)", description = "Revokes a badge from the specified user. Requires ROLE_ADMIN authority.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Badge removed"),
            @ApiResponse(responseCode = "403", description = "Caller is not an admin"),
            @ApiResponse(responseCode = "404", description = "User or badge not found"),
            @ApiResponse(responseCode = "409", description = "User does not have this badge")
    })
    public CompletableFuture<ResponseEntity<String>> removeBadge(
            @Parameter(description = "UUID of the user to revoke the badge from", required = true) @PathVariable UUID uuid,
            @RequestBody UUID badgeId,
            @RequestHeader("Authorization") String token) {
        return CompletableFuture.supplyAsync(() -> {
            UUID userId = jwtService.extractUserId(token.substring(7));
            Optional<User> callerOptional = userRepository.findById(userId);
            if (callerOptional.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Caller user not found");
            }
            User caller = callerOptional.get();
            if (caller.getAuthorities().stream()
                    .noneMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"))) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body("User is not an admin");
            }
            Optional<User> targetOptional = userRepository.findById(uuid);
            if (targetOptional.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Target user not found");
            }
            User userToRemoveBadge = targetOptional.get();
            if (!userToRemoveBadge.getBadges().contains(badgeId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body("Badge not found on user");
            }
            userToRemoveBadge.getBadges().remove(badgeId);
            userRepository.save(userToRemoveBadge);
            return ResponseEntity.ok("Badge removed");
        });
    }
}