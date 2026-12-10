package com.tatkal.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RateLimiterConfigTest {

    private final RateLimiterConfig config = new RateLimiterConfig();
    private final KeyResolver ipKeyResolver = config.ipKeyResolver();
    private final KeyResolver jwtUserKeyResolver = config.jwtUserKeyResolver();

    @Test
    void ipKeyResolverUsesRemoteAddressAndIgnoresForwardedForHeader() {
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/auth/login")
                .remoteAddress(new InetSocketAddress("192.168.10.25", 54321))
                .header("X-Forwarded-For", "1.2.3.4")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        String resolvedKey = ipKeyResolver.resolve(exchange).block();

        assertThat(resolvedKey).isEqualTo("ip:192.168.10.25");
    }

    @Test
    void ipKeyResolverHandlesMissingAndUnresolvedRemoteAddressesSafely() {
        MockServerWebExchange missingAddressExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/auth/login").build());
        assertThat(ipKeyResolver.resolve(missingAddressExchange).block()).isEqualTo("ip:unknown");

        MockServerWebExchange unresolvedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/auth/login")
                        .remoteAddress(InetSocketAddress.createUnresolved("10.20.30.40", 8080))
                        .build());
        assertThat(ipKeyResolver.resolve(unresolvedExchange).block()).isEqualTo("ip:10.20.30.40");
    }

    @Test
    void jwtUserKeyResolverUsesJwtSubjectAndIgnoresClientSuppliedUserHeader() {
        Jwt jwt = Jwt.withTokenValue("mock-token")
                .header("alg", "RS256")
                .issuer("tatkal-auth")
                .subject("passenger-42")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("roles", List.of("PASSENGER"))
                .build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("ROLE_PASSENGER")));

        MockServerHttpRequest request = MockServerHttpRequest.get("/api/bookings")
                .header("X-User-Id", "spoofed-user-999")
                .build();
        ServerWebExchange exchange = MockServerWebExchange.from(request).mutate()
                .principal(Mono.just(authentication))
                .build();

        String resolvedKey = jwtUserKeyResolver.resolve(exchange).block();

        assertThat(resolvedKey).isEqualTo("user:passenger-42");
    }

    @Test
    void jwtUserKeyResolverReturnsEmptyForMissingOrUnauthenticatedPrincipals() {
        MockServerWebExchange missingPrincipalExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/bookings")
                        .header("X-User-Id", "spoofed-user")
                        .build());
        assertThat(jwtUserKeyResolver.resolve(missingPrincipalExchange).blockOptional()).isEmpty();

        UsernamePasswordAuthenticationToken nonJwtPrincipal = new UsernamePasswordAuthenticationToken("user", "pass");
        ServerWebExchange unauthenticatedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/bookings").build()).mutate()
                .principal(Mono.just(nonJwtPrincipal))
                .build();
        assertThat(jwtUserKeyResolver.resolve(unauthenticatedExchange).blockOptional()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisRateLimiterFailsOpenByDefaultWhenRedisIsUnavailable() {
        ReactiveStringRedisTemplate failingRedisTemplate = mock(ReactiveStringRedisTemplate.class);
        when(failingRedisTemplate.execute(any(RedisScript.class), anyList(), anyList()))
                .thenReturn(Flux.error(new RuntimeException("Connection refused: localhost:6379")));

        RedisScript<List<Long>> script = mock(RedisScript.class);
        RedisRateLimiter rateLimiter = new RedisRateLimiter(2, 5, 1);

        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("reactiveStringRedisTemplate", failingRedisTemplate);
        context.getBeanFactory().registerSingleton("redisRequestRateLimiterScript", script);
        context.refresh();
        rateLimiter.setApplicationContext(context);

        RateLimiter.Response response = rateLimiter.isAllowed("auth-service", "ip:127.0.0.1").block();

        assertThat(response).isNotNull();
        assertThat(response.isAllowed()).isTrue();
        assertThat(response.getHeaders()).containsAllEntriesOf(
                Map.of(RedisRateLimiter.REMAINING_HEADER, "-1"));
    }

    @Test
    void failClosedFilterRejectsRequestWhenRedisFallbackMarkerIsPresent() {
        GlobalFilter failClosedFilter = config.failClosedRateLimitFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/bookings").build());
        exchange.getResponse().getHeaders().add(RedisRateLimiter.REMAINING_HEADER, "-1");

        GatewayFilterChain chain = ex -> Mono.empty();

        Throwable error = null;
        try {
            failClosedFilter.filter(exchange, chain).block();
        } catch (Throwable ex) {
            error = ex;
        }

        assertThat(error)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Redis failed");
    }
}
