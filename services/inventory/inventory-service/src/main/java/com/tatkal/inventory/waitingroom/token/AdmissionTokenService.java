package com.tatkal.inventory.waitingroom.token;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.tatkal.inventory.common.config.AppProperties;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Signs and verifies HS256 admission tokens using Nimbus JOSE+JWT
 * (same library as auth-service).
 */
@Service
public class AdmissionTokenService {

    public record IssuedToken(String token, Instant expiresAt, String jti) {
    }

    public record VerifiedClaims(String userId, Long trainRunId, String classCode, String jti, Instant expiresAt) {
    }

    private final AppProperties properties;
    private final Clock clock;

    public AdmissionTokenService(AppProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedToken issue(String userId, Long trainRunId, String classCode) {
        byte[] secret = requireSecret();
        long ttlSeconds = properties.admissionTtlSeconds() > 0 ? properties.admissionTtlSeconds() : 300;
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        String jti = UUID.randomUUID().toString();

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer())
                .subject(userId)
                .claim("trainRunId", trainRunId)
                .claim("classCode", classCode)
                .jwtID(jti)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .build();

        try {
            SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            signedJwt.sign(new MACSigner(secret));
            return new IssuedToken(signedJwt.serialize(), expiresAt, jti);
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign admission token", ex);
        }
    }

    public VerifiedClaims verify(String token) {
        byte[] secret = requireSecret();
        try {
            SignedJWT signedJwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(signedJwt.getHeader().getAlgorithm())) {
                throw new IllegalArgumentException("Unexpected JWT algorithm");
            }
            if (!signedJwt.verify(new MACVerifier(secret))) {
                throw new IllegalArgumentException("Invalid admission token signature");
            }
            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            if (!issuer().equals(claims.getIssuer())) {
                throw new IllegalArgumentException("Invalid admission token issuer");
            }
            Date exp = claims.getExpirationTime();
            if (exp == null || !exp.toInstant().isAfter(clock.instant())) {
                throw new IllegalArgumentException("Admission token has expired");
            }
            return new VerifiedClaims(
                    claims.getSubject(),
                    claims.getLongClaim("trainRunId"),
                    claims.getStringClaim("classCode"),
                    claims.getJWTID(),
                    exp.toInstant());
        } catch (ParseException | JOSEException ex) {
            throw new IllegalArgumentException("Malformed admission token", ex);
        }
    }

    public long getTtlSeconds() {
        return properties.admissionTtlSeconds() > 0 ? properties.admissionTtlSeconds() : 300;
    }

    private String issuer() {
        String configured = properties.admissionIssuer();
        return (configured == null || configured.isBlank()) ? "tatkal-inventory" : configured;
    }

    private byte[] requireSecret() {
        String raw = properties.admissionTokenSecret();
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("ADMISSION_TOKEN_SECRET must be configured");
        }
        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("ADMISSION_TOKEN_SECRET must be at least 32 bytes for HS256");
        }
        return bytes;
    }
}
