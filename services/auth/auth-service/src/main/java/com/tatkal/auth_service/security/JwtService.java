package com.tatkal.auth_service.security;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.tatkal.auth_service.config.JwtProperties;
import com.tatkal.auth_service.entity.User;

@Service
public class JwtService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtService(JwtEncoder jwtEncoder, JwtProperties properties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    public String generateAccessToken(User user) {
        // Read the clock once so exp - iat is exactly the configured lifetime.
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(properties.accessTokenTtlSeconds());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                // sub is the user ID (as a string), not the email: emails can change, IDs don't.
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                // jti uniquely identifies this token.
                .id(UUID.randomUUID().toString())
                .claim("email", user.getEmail())
                // Always an array, with plain role names (no ROLE_ prefix).
                .claim("roles", List.of(user.getRole().name()))
                .build();

        // Pin the algorithm explicitly. The encoder picks the signing key by
        // matching this algorithm and the kid, and adds the kid to the header.
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();

        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long getAccessTokenTtlSeconds() {
        return properties.accessTokenTtlSeconds();
    }
}