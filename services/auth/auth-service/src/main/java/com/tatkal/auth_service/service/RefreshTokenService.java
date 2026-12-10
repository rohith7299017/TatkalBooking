package com.tatkal.auth_service.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tatkal.auth_service.config.JwtProperties;
import com.tatkal.auth_service.entity.RefreshToken;
import com.tatkal.auth_service.entity.User;
import com.tatkal.auth_service.exception.RefreshTokenInvalidException;
import com.tatkal.auth_service.repository.RefreshTokenRepository;
import com.tatkal.auth_service.repository.UserRepository;

@Service
public class RefreshTokenService {

    // 32 bytes = 256 bits of randomness, as the spec requires.
    private static final int TOKEN_BYTES = 32;

    // SecureRandom is thread-safe; one shared instance is fine.
    private final SecureRandom secureRandom = new SecureRandom();

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final JwtProperties properties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository,
                               UserRepository userRepository,
                               JwtProperties properties,
                               Clock clock) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.properties = properties;
        this.clock = clock;
    }

    /** The user plus the NEW raw refresh token issued during rotation. */
    public record Rotation(User user, String refreshToken) {}

    /**
     * Creates a refresh token for the user and returns the RAW value.
     * Only its SHA-256 hash is stored, so the raw value exists here and in
     * the client's hands, and nowhere else.
     */
    @Transactional
    public String create(User user) {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken entity = new RefreshToken();
        entity.setUserId(user.getId());
        entity.setTokenHash(hash(rawToken));
        entity.setExpiresAt(clock.instant().plusSeconds(properties.refreshTokenTtlSeconds()));
        refreshTokenRepository.save(entity);

        return rawToken;
    }

    /**
     * Rotation: revoke the presented token and issue a new one.
     * Every failure throws the same exception.
     */
    @Transactional
    public Rotation rotate(String rawToken) {
        Instant now = clock.instant();

        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash(rawToken))
                .orElseThrow(RefreshTokenInvalidException::new);

        // Reload the user: the account may have been disabled since login.
        User user = userRepository.findById(stored.getUserId())
                .filter(User::isEnabled)
                .orElseThrow(RefreshTokenInvalidException::new);

        // Atomic check-and-revoke. 0 rows = revoked, expired, or lost a race.
        if (refreshTokenRepository.revokeIfActive(stored.getId(), now) == 0) {
            throw new RefreshTokenInvalidException();
        }

        return new Rotation(user, create(user));
    }

    /** Logout: revoke if the token exists. Never fails, so it leaks nothing. */
    @Transactional
    public void revoke(String rawToken) {
        refreshTokenRepository.findByTokenHash(hash(rawToken)).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
    }

    // SHA-256 as 64 lowercase hex characters (matches the CHAR(64) column).
    // No salt needed: the input is already 256 random bits, unlike a password.
    private String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // Every JVM must support SHA-256, so this cannot happen.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}