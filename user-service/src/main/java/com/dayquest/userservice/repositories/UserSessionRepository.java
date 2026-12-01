package com.dayquest.userservice.repositories;

import com.dayquest.userservice.models.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findByTokenHash(String tokenHash);

    List<UserSession> findByTokenFamily(UUID tokenFamily);

    List<UserSession> findByUserIdAndRotatedAtIsNullAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(
            UUID userId, LocalDateTime now);

    List<UserSession> findByUserIdAndRevokedAtIsNull(UUID userId);
}
