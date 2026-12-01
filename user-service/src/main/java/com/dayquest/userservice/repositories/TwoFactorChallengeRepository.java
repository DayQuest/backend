package com.dayquest.userservice.repositories;

import com.dayquest.userservice.enums.TwoFactorChallengePurpose;
import com.dayquest.userservice.models.TwoFactorChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TwoFactorChallengeRepository extends JpaRepository<TwoFactorChallenge, UUID> {

    Optional<TwoFactorChallenge> findByTokenHash(String tokenHash);

    Optional<TwoFactorChallenge> findTopByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(
            UUID userId, TwoFactorChallengePurpose purpose);

    List<TwoFactorChallenge> findByUserIdAndPurposeAndUsedFalse(UUID userId, TwoFactorChallengePurpose purpose);

    void deleteByUserId(UUID userId);
}
