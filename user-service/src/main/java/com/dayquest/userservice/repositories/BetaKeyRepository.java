package com.dayquest.userservice.repositories;

import com.dayquest.userservice.models.BetaKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BetaKeyRepository extends JpaRepository<BetaKey, UUID> {

    Optional<BetaKey> findByKeyCode(String keyCode);

    boolean existsByKeyCode(String keyCode);

    List<BetaKey> findAllByOrderByCreatedAtDesc();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE BetaKey b SET b.useCount = b.useCount + 1 " +
           "WHERE b.id = :id AND b.active = true AND b.useCount < b.maxUses " +
           "AND (b.expiresAt IS NULL OR b.expiresAt > :now)")
    int incrementUseCountIfAvailable(@Param("id") UUID id, @Param("now") LocalDateTime now);
}
