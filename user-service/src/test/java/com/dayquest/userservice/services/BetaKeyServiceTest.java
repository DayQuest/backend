package com.dayquest.userservice.services;

import com.dayquest.common.exception.InvalidRequestException;
import com.dayquest.userservice.dto.BetaKeyDTO;
import com.dayquest.userservice.dto.CreateBetaKeyRequest;
import com.dayquest.userservice.exceptions.InvalidBetaKeyException;
import com.dayquest.userservice.models.BetaKey;
import com.dayquest.userservice.models.BetaKeyRedemption;
import com.dayquest.userservice.models.User;
import com.dayquest.userservice.repositories.BetaKeyRedemptionRepository;
import com.dayquest.userservice.repositories.BetaKeyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("BetaKeyService Unit Tests")
class BetaKeyServiceTest {

    @Mock
    private BetaKeyRepository betaKeyRepository;

    @Mock
    private BetaKeyRedemptionRepository redemptionRepository;

    private BetaKeyService betaKeyService;
    private User user;

    @BeforeEach
    void setUp() {
        betaKeyService = new BetaKeyService(betaKeyRepository, redemptionRepository);
        betaKeyService.setBetaRequired(true);

        user = new User();
        user.setUuid(UUID.randomUUID());
        user.setUsername("alice");
    }

    @Test
    @DisplayName("Should validate active key with remaining uses (including dashless input)")
    void shouldValidateActiveKeyIncludingDashlessInput() {
        BetaKey key = BetaKey.builder()
                .id(UUID.randomUUID())
                .keyCode("ABCD-EF12-3456")
                .maxUses(5)
                .useCount(2)
                .active(true)
                .build();

        when(betaKeyRepository.findByKeyCode("ABCDEF123456")).thenReturn(Optional.empty());
        when(betaKeyRepository.findByKeyCode("ABCD-EF12-3456")).thenReturn(Optional.of(key));

        assertTrue(betaKeyService.isKeyValid("abcdef123456"));
    }

    @Test
    @DisplayName("Should reject expired, revoked, or exhausted beta keys")
    void shouldRejectUnavailableKeys() {
        BetaKey expired = BetaKey.builder()
                .id(UUID.randomUUID())
                .keyCode("EXPIRED-1")
                .maxUses(5)
                .useCount(0)
                .active(true)
                .expiresAt(LocalDateTime.now().minusMinutes(1))
                .build();
        BetaKey revoked = BetaKey.builder()
                .id(UUID.randomUUID())
                .keyCode("REVOKED-1")
                .maxUses(5)
                .useCount(1)
                .active(false)
                .build();
        BetaKey exhausted = BetaKey.builder()
                .id(UUID.randomUUID())
                .keyCode("FULL-1")
                .maxUses(2)
                .useCount(2)
                .active(true)
                .build();

        when(betaKeyRepository.findByKeyCode("EXPIRED-1")).thenReturn(Optional.of(expired));
        when(betaKeyRepository.findByKeyCode("REVOKED-1")).thenReturn(Optional.of(revoked));
        when(betaKeyRepository.findByKeyCode("FULL-1")).thenReturn(Optional.of(exhausted));

        assertFalse(betaKeyService.isKeyValid("EXPIRED-1"));
        assertFalse(betaKeyService.isKeyValid("REVOKED-1"));
        assertFalse(betaKeyService.isKeyValid("FULL-1"));
        assertFalse(betaKeyService.isKeyValid("   "));
    }

    @Test
    @DisplayName("Should consume multi-use key atomically and record redemption")
    void shouldConsumeKeyAtomicallyAndRecordRedemption() {
        UUID keyId = UUID.randomUUID();
        BetaKey key = BetaKey.builder()
                .id(keyId)
                .keyCode("FRIENDS2026")
                .maxUses(10)
                .useCount(3)
                .active(true)
                .build();

        when(betaKeyRepository.findByKeyCode("FRIENDS2026")).thenReturn(Optional.of(key));
        when(betaKeyRepository.incrementUseCountIfAvailable(eq(keyId), any(LocalDateTime.class))).thenReturn(1);
        when(redemptionRepository.save(any(BetaKeyRedemption.class))).thenAnswer(inv -> inv.getArgument(0));

        betaKeyService.consumeKeyForUser("friends2026", user);

        verify(betaKeyRepository).incrementUseCountIfAvailable(eq(keyId), any(LocalDateTime.class));
        verify(redemptionRepository).save(argThat(r -> r.getBetaKey() == key && r.getUser() == user));
    }

    @Test
    @DisplayName("Should throw InvalidBetaKeyException when atomic update returns 0")
    void shouldThrowWhenKeyExhaustedConcurrently() {
        UUID keyId = UUID.randomUUID();
        BetaKey key = BetaKey.builder()
                .id(keyId)
                .keyCode("ONCE-ONLY")
                .maxUses(1)
                .useCount(1)
                .active(true)
                .build();

        when(betaKeyRepository.findByKeyCode("ONCE-ONLY")).thenReturn(Optional.of(key));
        when(betaKeyRepository.incrementUseCountIfAvailable(eq(keyId), any(LocalDateTime.class))).thenReturn(0);

        assertThrows(InvalidBetaKeyException.class,
                () -> betaKeyService.consumeKeyForUser("ONCE-ONLY", user));
        verify(redemptionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should skip beta key check when dayquest.beta.required is false")
    void shouldSkipBetaKeyCheckWhenFlagDisabled() {
        betaKeyService.setBetaRequired(false);

        assertDoesNotThrow(() -> betaKeyService.consumeKeyForUser(null, user));
        verifyNoInteractions(betaKeyRepository, redemptionRepository);
    }

    @Test
    @DisplayName("Should batch-mint auto-generated keys and custom multi-use keys")
    void shouldMintBatchAndCustomKeys() {
        when(betaKeyRepository.existsByKeyCode(anyString())).thenReturn(false);
        when(betaKeyRepository.save(any(BetaKey.class))).thenAnswer(inv -> {
            BetaKey b = inv.getArgument(0);
            b.setId(UUID.randomUUID());
            return b;
        });

        CreateBetaKeyRequest batchReq = CreateBetaKeyRequest.builder()
                .label("Wave 1")
                .count(3)
                .maxUses(2)
                .build();
        List<BetaKeyDTO> batchResult = betaKeyService.createKeys(batchReq);
        assertEquals(3, batchResult.size());
        assertEquals(2, batchResult.get(0).getMaxUses());
        assertTrue(batchResult.get(0).getKeyCode().matches("^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$"));

        CreateBetaKeyRequest customReq = CreateBetaKeyRequest.builder()
                .keyCode("discord_vip")
                .label("Discord")
                .maxUses(25)
                .build();
        List<BetaKeyDTO> customResult = betaKeyService.createKeys(customReq);
        assertEquals(1, customResult.size());
        assertEquals("DISCORD_VIP", customResult.get(0).getKeyCode());
        assertEquals(25, customResult.get(0).getRemainingUses());
    }

    @Test
    @DisplayName("Should reject custom code with count > 1")
    void shouldRejectCustomCodeWithBatchCount() {
        CreateBetaKeyRequest req = CreateBetaKeyRequest.builder()
                .keyCode("VIP2026")
                .count(2)
                .build();

        assertThrows(InvalidRequestException.class, () -> betaKeyService.createKeys(req));
    }

    @Test
    @DisplayName("Should soft-revoke redeemed key and hard-delete unused key")
    void shouldSoftRevokeUsedKeyAndHardDeleteUnusedKey() {
        UUID usedId = UUID.randomUUID();
        BetaKey usedKey = BetaKey.builder().id(usedId).keyCode("USED-KEY").useCount(2).active(true).build();
        when(betaKeyRepository.findById(usedId)).thenReturn(Optional.of(usedKey));

        String revokeAction = betaKeyService.deleteOrRevokeKey(usedId);
        assertEquals("revoked", revokeAction);
        assertFalse(usedKey.isActive());
        assertNotNull(usedKey.getRevokedAt());
        verify(betaKeyRepository).save(usedKey);
        verify(betaKeyRepository, never()).delete(usedKey);

        UUID unusedId = UUID.randomUUID();
        BetaKey unusedKey = BetaKey.builder().id(unusedId).keyCode("UNUSED-KEY").useCount(0).active(true).build();
        when(betaKeyRepository.findById(unusedId)).thenReturn(Optional.of(unusedKey));

        String deleteAction = betaKeyService.deleteOrRevokeKey(unusedId);
        assertEquals("deleted", deleteAction);
        verify(betaKeyRepository).delete(unusedKey);
    }
}
