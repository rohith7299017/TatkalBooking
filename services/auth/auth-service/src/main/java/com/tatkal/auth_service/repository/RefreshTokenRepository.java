package com.tatkal.auth_service.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.tatkal.auth_service.entity.RefreshToken;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    // Atomic "revoke if still usable". Returns 1 if THIS call revoked the token,
    // 0 if it was already revoked, expired or missing. Two parallel refreshes
    // with the same token can never both get 1, because MySQL locks the row
    // while the first UPDATE runs.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshToken r
               SET r.revoked = true
             WHERE r.id = :id
               AND r.revoked = false
               AND r.expiresAt > :now
            """)
    int revokeIfActive(@Param("id") Long id, @Param("now") Instant now);
}