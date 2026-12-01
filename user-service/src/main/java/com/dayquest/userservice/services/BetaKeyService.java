package com.dayquest.userservice.services;

import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.BetaKeyDTO;
import com.dayquest.userservice.dto.BetaKeyRedemptionDTO;
import com.dayquest.userservice.dto.CreateBetaKeyRequest;
import com.dayquest.userservice.exceptions.InvalidBetaKeyException;
import com.dayquest.userservice.models.BetaKey;
import com.dayquest.userservice.models.BetaKeyRedemption;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BetaKeyRedemptionRepository;
import com.dayquest.userservice.repositories.BetaKeyRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class BetaKeyService {

    private static final char[] KEY_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final BetaKeyRepository betaKeyRepository;
    private final BetaKeyRedemptionRepository redemptionRepository;

    @Value("${dayquest.beta.required:true}")
    private boolean betaRequired = true;

    public BetaKeyService(BetaKeyRepository betaKeyRepository, BetaKeyRedemptionRepository redemptionRepository) {
        this.betaKeyRepository = betaKeyRepository;
        this.redemptionRepository = redemptionRepository;
    }

    public boolean isBetaRequired() {
        return betaRequired;
    }

    public void setBetaRequired(boolean betaRequired) {
        this.betaRequired = betaRequired;
    }

    public boolean isKeyValid(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return false;
        }
        Optional<BetaKey> keyOpt = findKeyByRawInput(rawKey);
        if (keyOpt.isEmpty()) {
            return false;
        }
        BetaKey key = keyOpt.get();
        return isUsable(key, LocalDateTime.now());
    }

    @Transactional
    public void consumeKeyForUser(String rawKey, User user) {
        if (!betaRequired) {
            return;
        }
        if (rawKey == null || rawKey.isBlank()) {
            throw new InvalidBetaKeyException("Invalid beta key");
        }

        BetaKey key = findKeyByRawInput(rawKey)
                .orElseThrow(() -> new InvalidBetaKeyException("Invalid beta key"));

        int updated = betaKeyRepository.incrementUseCountIfAvailable(key.getId(), LocalDateTime.now());
        if (updated != 1) {
            throw new InvalidBetaKeyException("Invalid beta key");
        }

        BetaKeyRedemption redemption = BetaKeyRedemption.builder()
                .betaKey(key)
                .user(user)
                .build();
        redemptionRepository.save(redemption);
    }

    @Transactional
    public List<BetaKeyDTO> createKeys(CreateBetaKeyRequest request) {
        int maxUses = request.getMaxUses() != null ? request.getMaxUses() : 1;
        if (maxUses < 1) {
            throw new InvalidRequestException("maxUses must be at least 1");
        }

        String label = request.getLabel() != null && !request.getLabel().isBlank()
                ? request.getLabel().trim()
                : null;

        if (request.getKeyCode() != null && !request.getKeyCode().isBlank()) {
            if (request.getCount() != null && request.getCount() > 1) {
                throw new InvalidRequestException("count cannot exceed 1 when a custom keyCode is specified");
            }
            String normalizedCustom = normalizeCustomCode(request.getKeyCode());
            if (betaKeyRepository.existsByKeyCode(normalizedCustom)) {
                throw new IllegalStateException("Beta key code already exists");
            }
            BetaKey saved = betaKeyRepository.save(BetaKey.builder()
                    .keyCode(normalizedCustom)
                    .label(label)
                    .maxUses(maxUses)
                    .useCount(0)
                    .active(true)
                    .expiresAt(request.getExpiresAt())
                    .build());
            return List.of(toDTO(saved, List.of()));
        }

        int count = request.getCount() != null ? request.getCount() : 1;
        if (count < 1 || count > 100) {
            throw new InvalidRequestException("count must be between 1 and 100");
        }

        List<BetaKeyDTO> created = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String code = generateUniqueCode();
            BetaKey saved = betaKeyRepository.save(BetaKey.builder()
                    .keyCode(code)
                    .label(label)
                    .maxUses(maxUses)
                    .useCount(0)
                    .active(true)
                    .expiresAt(request.getExpiresAt())
                    .build());
            created.add(toDTO(saved, List.of()));
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<BetaKeyDTO> listKeys() {
        List<BetaKey> keys = betaKeyRepository.findAllByOrderByCreatedAtDesc();
        List<BetaKeyDTO> dtos = new ArrayList<>(keys.size());
        for (BetaKey key : keys) {
            List<BetaKeyRedemption> redemptions = redemptionRepository.findByBetaKeyIdOrderByRedeemedAtDesc(key.getId());
            dtos.add(toDTO(key, redemptions));
        }
        return dtos;
    }

    /**
     * Soft-revokes keys that already have redemptions (preserving audit trail)
     * and hard-deletes unused keys.
     *
     * @return "revoked", "deleted", or null if not found
     */
    @Transactional
    public String deleteOrRevokeKey(UUID id) {
        Optional<BetaKey> keyOpt = betaKeyRepository.findById(id);
        if (keyOpt.isEmpty()) {
            return null;
        }

        BetaKey key = keyOpt.get();
        if (key.getUseCount() > 0) {
            key.setActive(false);
            if (key.getRevokedAt() == null) {
                key.setRevokedAt(LocalDateTime.now());
            }
            betaKeyRepository.save(key);
            return "revoked";
        }

        betaKeyRepository.delete(key);
        return "deleted";
    }

    private Optional<BetaKey> findKeyByRawInput(String rawKey) {
        String normalized = rawKey.trim().toUpperCase(Locale.ROOT);
        Optional<BetaKey> exact = betaKeyRepository.findByKeyCode(normalized);
        if (exact.isPresent()) {
            return exact;
        }
        if (!normalized.contains("-") && normalized.length() == 12 && normalized.matches("^[A-Z0-9]{12}$")) {
            String dashed = normalized.substring(0, 4) + "-"
                    + normalized.substring(4, 8) + "-"
                    + normalized.substring(8, 12);
            return betaKeyRepository.findByKeyCode(dashed);
        }
        return Optional.empty();
    }

    private boolean isUsable(BetaKey key, LocalDateTime now) {
        if (!key.isActive()) {
            return false;
        }
        if (key.getUseCount() >= key.getMaxUses()) {
            return false;
        }
        return key.getExpiresAt() == null || key.getExpiresAt().isAfter(now);
    }

    private String normalizeCustomCode(String rawCode) {
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() < 4 || normalized.length() > 32 || !normalized.matches("^[A-Z0-9_-]+$")) {
            throw new InvalidRequestException("Custom beta key must be 4-32 characters (A-Z, 0-9, -, _)");
        }
        return normalized;
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            String candidate = generateFormattedCode();
            if (!betaKeyRepository.existsByKeyCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Failed to generate unique beta key");
    }

    String generateFormattedCode() {
        StringBuilder builder = new StringBuilder(14);
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                builder.append('-');
            }
            builder.append(KEY_CHARS[RANDOM.nextInt(KEY_CHARS.length)]);
        }
        return builder.toString();
    }

    private BetaKeyDTO toDTO(BetaKey key, List<BetaKeyRedemption> redemptions) {
        int remaining = Math.max(0, key.getMaxUses() - key.getUseCount());
        List<BetaKeyRedemptionDTO> redemptionDTOs = redemptions.stream()
                .map(r -> BetaKeyRedemptionDTO.builder()
                        .id(r.getId())
                        .userId(r.getUser() != null ? r.getUser().getUuid() : null)
                        .username(r.getUser() != null ? r.getUser().getUsername() : null)
                        .redeemedAt(r.getRedeemedAt())
                        .build())
                .toList();

        return BetaKeyDTO.builder()
                .id(key.getId())
                .keyCode(key.getKeyCode())
                .label(key.getLabel())
                .maxUses(key.getMaxUses())
                .useCount(key.getUseCount())
                .remainingUses(remaining)
                .inUse(key.getUseCount() > 0)
                .active(key.isActive())
                .expiresAt(key.getExpiresAt())
                .createdAt(key.getCreatedAt())
                .revokedAt(key.getRevokedAt())
                .redemptions(redemptionDTOs)
                .build();
    }
}
