package com.tatkal.auth_service.config;

import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

@Configuration
public class JwtConfig {
    @Bean
    public RSAKey rsaKey(JwtProperties props) throws Exception {
        RSAPrivateKey privateKey;
        RSAPublicKey publicKey;

        // PKCS#8 private key ("BEGIN PRIVATE KEY") and X.509 public key ("BEGIN PUBLIC
        // KEY")
        try (InputStream in = props.privateKey().getInputStream()) {
            privateKey = RsaKeyConverters.pkcs8().convert(in);
        }
        try (InputStream in = props.publicKey().getInputStream()) {
            publicKey = RsaKeyConverters.x509().convert(in);
        }

        // kid = thumbprint of the key itself, so the same key always gets the same kid
        // across restarts. A random kid would break verification of earlier tokens.
        String kid = new RSAKey.Builder(publicKey)
                .build()
                .computeThumbprint()
                .toString();

        return new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyID(kid)
                .build();
    }

    // Signs JWTs. Spring picks the key by matching the kid and algorithm in the
    // header.
    @Bean
    public JwtEncoder jwtEncoder(RSAKey rsaKey) {
        JWKSource<SecurityContext> jwkSource = new ImmutableJWKSet<>(new JWKSet(rsaKey));
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public JwtDecoder jwtDecoder(RSAKey rsaKey, JwtProperties props) throws JOSEException {
        RSAPublicKey publicKey = rsaKey.toRSAPublicKey();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();

        // Default validators check the signature timing (exp/nbf); the issuer validator
        // additionally rejects any token whose "iss" is not tatkal-auth.
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithIssuer(props.issuer());
        decoder.setJwtValidator(validator);
        return decoder;
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}