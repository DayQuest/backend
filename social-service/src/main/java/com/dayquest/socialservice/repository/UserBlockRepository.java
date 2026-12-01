package com.dayquest.socialservice.repository;

import com.dayquest.socialservice.model.UserBlock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserBlockRepository extends JpaRepository<UserBlock, UUID> {

    Optional<UserBlock> findByBlockerUuidAndBlockedUuid(UUID blockerUuid, UUID blockedUuid);

    Page<UserBlock> findByBlockerUuid(UUID blockerUuid, Pageable pageable);

    boolean existsByBlockerUuidAndBlockedUuid(UUID blockerUuid, UUID blockedUuid);

    /**
     * All users whose content must be hidden from {@code userUuid}: users they
     * blocked plus users that blocked them.
     */
    @Query("""
            select b.blockedUuid from UserBlock b where b.blockerUuid = :userUuid
            union
            select b.blockerUuid from UserBlock b where b.blockedUuid = :userUuid
            """)
    List<UUID> findHiddenUserIds(@Param("userUuid") UUID userUuid);

    void deleteByBlockerUuidAndBlockedUuid(UUID blockerUuid, UUID blockedUuid);

    long countByBlockerUuid(UUID blockerUuid);

    @Modifying
    @Query("DELETE FROM UserBlock b WHERE b.blockerUuid = :userUuid OR b.blockedUuid = :userUuid")
    int deleteAllForUser(@Param("userUuid") UUID userUuid);
}
