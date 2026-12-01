package com.dayquest.userservice.repositories;

import com.dayquest.userservice.models.BetaKeyRedemption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BetaKeyRedemptionRepository extends JpaRepository<BetaKeyRedemption, UUID> {

    List<BetaKeyRedemption> findByBetaKeyIdOrderByRedeemedAtDesc(UUID betaKeyId);

    List<BetaKeyRedemption> findAllByOrderByRedeemedAtDesc();
}
