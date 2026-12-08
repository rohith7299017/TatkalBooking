package com.tatkal.api_gateway.config;

import java.net.InetSocketAddress;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import reactor.core.publisher.Mono;

@Configuration
public class RateLimiterConfig {

    private static final String IP_KEY_PREFIX = "ip:";
    private static final String USER_KEY_PREFIX = "user:";
    private static final String UNKNOWN_IP = "unknown";

    /**
     * Resolves rate-limit keys for public authentication routes using the
     * TCP remote address only (ignoring client-supplied X-Forwarded-For headers).
     */
    @Bean("ipKeyResolver")
    public KeyResolver ipKeyResolver() {
        return exchange -> {
            InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
            if (remoteAddress == null) {
                return Mono.just(IP_KEY_PREFIX + UNKNOWN_IP);
            }

            String clientIp = remoteAddress.getAddress() != null
                    ? remoteAddress.getAddress().getHostAddress()
                    : remoteAddress.getHostString();

            if (clientIp == null || clientIp.isBlank()) {
                return Mono.just(IP_KEY_PREFIX + UNKNOWN_IP);
            }

            return Mono.just(IP_KEY_PREFIX + clientIp);
        };
    }

    /**
     * Resolves rate-limit keys for protected routes from the verified JWT subject.
     * Unauthenticated or missing principals yield an empty Mono so callers never
     * share a generic rate-limit bucket, and client-supplied X-User-Id headers are ignored.
     */
    @Bean("jwtUserKeyResolver")
    @Primary
    public KeyResolver jwtUserKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .filter(Authentication::isAuthenticated)
                .ofType(JwtAuthenticationToken.class)
                .flatMap(jwtAuth -> {
                    String subject = jwtAuth.getToken().getSubject();
                    if (subject == null || subject.isBlank()) {
                        return Mono.empty();
                    }
                    return Mono.just(USER_KEY_PREFIX + subject);
                });
    }

    /**
     * Optional fail-closed guard activated only when gateway.rate-limit.fail-open=false.
     * RedisRateLimiter returns X-RateLimit-Remaining=-1 when Redis script execution fails.
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE - 1)
    @ConditionalOnProperty(name = "gateway.rate-limit.fail-open", havingValue = "false")
    public GlobalFilter failClosedRateLimitFilter() {
        return (exchange, chain) -> {
            if (!ServerWebExchangeUtils.isAlreadyRouted(exchange)
                    && "-1".equals(exchange.getResponse().getHeaders().getFirst(RedisRateLimiter.REMAINING_HEADER))) {
                return Mono.error(new IllegalStateException("Rate limiter unavailable because Redis failed"));
            }
            return chain.filter(exchange);
        };
    }
}
