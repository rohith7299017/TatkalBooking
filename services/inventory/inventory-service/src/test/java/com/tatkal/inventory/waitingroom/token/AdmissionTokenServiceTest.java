package com.tatkal.inventory.waitingroom.token;

import com.tatkal.inventory.common.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdmissionTokenServiceTest {

    private static final String SECRET = "super-secret-hs256-key-at-least-32-bytes!";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-23T05:00:00Z");

    private AdmissionTokenService serviceWith(String secret, Instant now, long ttlSeconds) {
        AppProperties props = new AppProperties(
                "internal-key",
                secret,
                ttlSeconds,
                "tatkal-inventory",
                300,
                600,
                "SKIP_LOCKED",
                new AppProperties.Scheduling(false, 5000, 1000, 1000),
                new AppProperties.WaitingRoom(2000, 15000, 600000));
        return new AdmissionTokenService(props, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void issuesAndVerifiesValidHs256AdmissionToken() {
        AdmissionTokenService service = serviceWith(SECRET, FIXED_NOW, 300);

        AdmissionTokenService.IssuedToken issued = service.issue("42", 101L, "3A");
        AdmissionTokenService.VerifiedClaims claims = service.verify(issued.token());

        assertThat(claims.userId()).isEqualTo("42");
        assertThat(claims.trainRunId()).isEqualTo(101L);
        assertThat(claims.classCode()).isEqualTo("3A");
        assertThat(claims.jti()).isEqualTo(issued.jti());
        assertThat(claims.expiresAt()).isEqualTo(FIXED_NOW.plusSeconds(300));
    }

    @Test
    void rejectsTamperedToken() {
        AdmissionTokenService service = serviceWith(SECRET, FIXED_NOW, 300);
        String token = service.issue("42", 101L, "3A").token();
        String tampered = token.substring(0, token.length() - 2) + "xx";

        assertThatThrownBy(() -> service.verify(tampered))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTokenSignedWithDifferentSecret() {
        AdmissionTokenService issuer = serviceWith(SECRET, FIXED_NOW, 300);
        AdmissionTokenService verifier = serviceWith("another-secret-hs256-key-at-least-32-bytes!", FIXED_NOW, 300);

        String token = issuer.issue("42", 101L, "3A").token();
        assertThatThrownBy(() -> verifier.verify(token))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsExpiredToken() {
        AdmissionTokenService issuer = serviceWith(SECRET, FIXED_NOW, 60);
        AdmissionTokenService laterVerifier = serviceWith(SECRET, FIXED_NOW.plusSeconds(61), 60);

        String token = issuer.issue("42", 101L, "3A").token();
        assertThatThrownBy(() -> laterVerifier.verify(token))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void rejectsShortSecret() {
        AdmissionTokenService weak = serviceWith("too-short", FIXED_NOW, 300);
        assertThatThrownBy(() -> weak.issue("42", 101L, "3A"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
