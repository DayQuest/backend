package com.dayquest.userservice.controllers;

import com.dayquest.userservice.dto.BetaKeyDTO;
import com.dayquest.userservice.dto.BetaKeyValidationRequest;
import com.dayquest.userservice.dto.CreateBetaKeyRequest;
import com.dayquest.userservice.services.BetaKeyService;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BetaKeyController Unit Tests")
class BetaKeyControllerTest {

    @Mock
    private BetaKeyService betaKeyService;

    @InjectMocks
    private BetaKeyController controller;

    @Test
    @DisplayName("Should validate beta key publicly")
    void shouldValidateBetaKeyPublicly() {
        when(betaKeyService.isKeyValid("ABCD-1234-EFGH")).thenReturn(true);

        ResponseEntity<Boolean> response = controller.isValid(new BetaKeyValidationRequest("ABCD-1234-EFGH"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Boolean.TRUE, response.getBody());
    }

    @Test
    @DisplayName("Should forbid non-admin users from minting, listing, or deleting beta keys")
    void shouldForbidNonAdminUsers() {
        assertEquals(HttpStatus.FORBIDDEN,
                controller.createKeys("ROLE_USER", new CreateBetaKeyRequest()).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                controller.listKeys("ROLE_USER").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                controller.deleteKey(UUID.randomUUID(), "").getStatusCode());
    }

    @Test
    @DisplayName("Should allow ROLE_ADMIN to mint, list, and revoke/delete keys")
    void shouldAllowAdminOperations() {
        UUID id = UUID.randomUUID();
        BetaKeyDTO dto = BetaKeyDTO.builder().id(id).keyCode("VIP-2026").maxUses(10).useCount(0).active(true).build();
        when(betaKeyService.createKeys(any())).thenReturn(List.of(dto));
        when(betaKeyService.listKeys()).thenReturn(List.of(dto));
        when(betaKeyService.deleteOrRevokeKey(id)).thenReturn("deleted");

        ResponseEntity<?> createRes = controller.createKeys("ROLE_USER, ROLE_ADMIN", new CreateBetaKeyRequest());
        assertEquals(HttpStatus.CREATED, createRes.getStatusCode());

        ResponseEntity<?> listRes = controller.listKeys("ROLE_ADMIN");
        assertEquals(HttpStatus.OK, listRes.getStatusCode());

        ResponseEntity<?> deleteRes = controller.deleteKey(id, "ROLE_ADMIN");
        assertEquals(HttpStatus.OK, deleteRes.getStatusCode());
    }
}
