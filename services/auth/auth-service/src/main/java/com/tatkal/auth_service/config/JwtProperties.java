package com.tatkal.auth_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(
    Resource privateKey,
    Resource publicKey,
    String issuer,
    Long accessTokenTtlSeconds,
    Long refreshTokenTtlSeconds
) {
    
}
