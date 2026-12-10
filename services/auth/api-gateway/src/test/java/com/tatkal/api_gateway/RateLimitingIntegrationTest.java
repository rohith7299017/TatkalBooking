package com.tatkal.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.RouteToRequestUrlFilter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.support.ConfigurationService;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.sun.net.httpserver.HttpServer;

import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(RateLimitingIntegrationTest.InMemoryRateLimiterTestConfig.class)
class RateLimitingIntegrationTest {

    private static HttpServer mockBackendServer;
    private static String jwksJson;
    private static PrivateKey rsaPrivateKey;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private GatewayProperties gatewayProperties;

    @Autowired
    private InMemoryTestRedisRateLimiter rateLimiter;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) throws Exception {
        ensureMockServerStarted();
        String baseUri = "http://127.0.0.1:" + mockBackendServer.getAddress().getPort();
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> baseUri + "/.well-known/jwks.json");
    }

    private static synchronized void ensureMockServerStarted() throws Exception {
        if (mockBackendServer != null) {
            return;
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        rsaPrivateKey = keyPair.getPrivate();
        
        RSAKey publicJwk = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                .keyID("test-key-1")
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        jwksJson = new JWKSet(publicJwk).toString();

        mockBackendServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockBackendServer.createContext("/.well-known/jwks.json", exchange -> {
            byte[] response = jwksJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response);
            }
        });
        mockBackendServer.createContext("/api/", exchange -> {
            String requestPath = exchange.getRequestURI().getPath();
            String userId = exchange.getRequestHeaders().getFirst("X-User-Id");
            String userRoles = exchange.getRequestHeaders().getFirst("X-User-Roles");
            String correlationId = exchange.getRequestHeaders().getFirst("X-Correlation-Id");
            String json = """
                    {"status":"ok","path":"%s","xUserId":"%s","xUserRoles":"%s","xCorrelationId":"%s"}
                    """.formatted(
                    requestPath,
                    userId != null ? userId : "",
                    userRoles != null ? userRoles : "",
                    correlationId != null ? correlationId : "");
            byte[] response = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response);
            }
        });
        mockBackendServer.start();
    }

    @AfterAll
    static void stopMockBackendServer() {
        if (mockBackendServer != null) {
            mockBackendServer.stop(0);
            mockBackendServer = null;
        }
    }

    @BeforeEach
    void resetBuckets() {
        rateLimiter.reset();
    }

    @TestConfiguration
    static class InMemoryRateLimiterTestConfig {

        @Bean
        @Primary
        InMemoryTestRedisRateLimiter inMemoryTestRedisRateLimiter(
                ReactiveStringRedisTemplate redisTemplate,
                RedisScript<List<Long>> redisRequestRateLimiterScript,
                ConfigurationService configurationService) {
            return new InMemoryTestRedisRateLimiter(
                    redisTemplate, redisRequestRateLimiterScript, configurationService);
        }

        @Bean
        @Order(RouteToRequestUrlFilter.ROUTE_TO_URL_FILTER_ORDER + 1)
        GlobalFilter redirectToMockBackendFilter() {
            return (exchange, chain) -> {
                URI originalUrl = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR);
                if (originalUrl != null && mockBackendServer != null) {
                    URI redirected = URI.create(
                            "http://127.0.0.1:" + mockBackendServer.getAddress().getPort()
                                    + originalUrl.getRawPath()
                                    + (originalUrl.getRawQuery() != null ? "?" + originalUrl.getRawQuery() : ""));
                    exchange.getAttributes().put(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR, redirected);
                }
                return chain.filter(exchange);
            };
        }
    }

    /**
     * In-memory token-bucket RedisRateLimiter backed by the real route configurations
     * bound from application.properties so tests exercise the full Gateway pipeline
     * without requiring a manually started Redis server.
     */
    static class InMemoryTestRedisRateLimiter extends RedisRateLimiter {

        private final Map<String, AtomicInteger> buckets = new ConcurrentHashMap<>();

        InMemoryTestRedisRateLimiter(
                ReactiveStringRedisTemplate redisTemplate,
                RedisScript<List<Long>> script,
                ConfigurationService configurationService) {
            super(redisTemplate, script, configurationService);
        }

        void reset() {
            buckets.clear();
        }

        @Override
        public Mono<Response> isAllowed(String routeId, String id) {
            Config routeConfig = getConfig().get(routeId);
            if (routeConfig == null) {
                return Mono.error(new IllegalArgumentException("No rate limit config for route: " + routeId));
            }

            int capacity = routeConfig.getBurstCapacity();
            int requested = routeConfig.getRequestedTokens();
            String bucketKey = routeId + "::" + id;

            AtomicInteger tokens = buckets.computeIfAbsent(bucketKey, k -> new AtomicInteger(capacity));
            while (true) {
                int current = tokens.get();
                if (current < requested) {
                    return Mono.just(new Response(false, getHeaders(routeConfig, (long) current)));
                }
                int updated = current - requested;
                if (tokens.compareAndSet(current, updated)) {
                    return Mono.just(new Response(true, getHeaders(routeConfig, (long) updated)));
                }
            }
        }
    }

    @Test
    void rateLimiterConfigurationLoadsExpectedRouteLimits() {
        Map<String, RouteDefinition> routesById = new ConcurrentHashMap<>();
        for (RouteDefinition route : gatewayProperties.getRoutes()) {
            routesById.put(route.getId(), route);
        }

        assertRouteRateLimit(routesById.get("auth-service"), "2", "5", "#{@ipKeyResolver}");
        assertRouteRateLimit(routesById.get("user-service"), "10", "20", "#{@jwtUserKeyResolver}");
        assertRouteRateLimit(routesById.get("admin-service"), "10", "20", "#{@jwtUserKeyResolver}");
        assertRouteRateLimit(routesById.get("inventory-service"), "10", "20", "#{@jwtUserKeyResolver}");
        assertRouteRateLimit(routesById.get("booking-service"), "2", "5", "#{@jwtUserKeyResolver}");

        assertThat(routesById.get("jwks-service").getFilters()).isEmpty();
    }

    @Test
    void authRouteUsesIpRateLimitingAndReturnsStandardized429WhenExceeded() {
        for (int i = 0; i < 5; i++) {
            webTestClient.post()
                    .uri("/api/auth/login")
                    .exchange()
                    .expectStatus().isOk()
                    .expectHeader().exists("X-RateLimit-Remaining");
        }

        String correlationId = "auth-rate-limit-corr-1";
        EntityExchangeResult<byte[]> exceeded = webTestClient.post()
                .uri("/api/auth/login")
                .header("X-Correlation-Id", correlationId)
                // Spoofed X-Forwarded-For must NOT bypass IP rate limiting
                .header("X-Forwarded-For", "198.51.100.77")
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectHeader().valueEquals("X-Correlation-Id", correlationId)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "1")
                .expectBody()
                .jsonPath("$.timestamp").isNotEmpty()
                .jsonPath("$.status").isEqualTo(429)
                .jsonPath("$.code").isEqualTo("RATE_LIMITED")
                .jsonPath("$.message").isEqualTo("Too many requests. Please try again later.")
                .jsonPath("$.path").isEqualTo("/api/auth/login")
                .jsonPath("$.correlationId").isEqualTo(correlationId)
                .jsonPath("$.details").isArray()
                .jsonPath("$.details.length()").isEqualTo(0)
                .returnResult();

        assertThat(new String(exceeded.getResponseBody(), StandardCharsets.UTF_8))
                .contains("\"code\":\"RATE_LIMITED\"");
    }

    @Test
    void protectedRoutesEnforceIndependentPerUserJwtLimitsAndGenerateMatchingCorrelationId() throws Exception {
        String user1Jwt = generateSignedJwt("user-101", List.of("PASSENGER"));
        String user2Jwt = generateSignedJwt("user-202", List.of("PASSENGER"));

        // Booking route limit is burstCapacity=5 for user-101
        for (int i = 0; i < 5; i++) {
            webTestClient.get()
                    .uri("/api/bookings/123")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Jwt)
                    // Spoofed X-User-Id must NOT alter user-101's bucket
                    .header("X-User-Id", "other-user-" + i)
                    .exchange()
                    .expectStatus().isOk();
        }

        // 6th request for user-101 hits 429 without client-provided X-Correlation-Id
        EntityExchangeResult<byte[]> exceeded = webTestClient.get()
                .uri("/api/bookings/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Jwt)
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().contentType(MediaType.APPLICATION_JSON)
                .expectHeader().exists("X-Correlation-Id")
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "1")
                .expectBody()
                .jsonPath("$.status").isEqualTo(429)
                .jsonPath("$.code").isEqualTo("RATE_LIMITED")
                .jsonPath("$.message").isEqualTo("Too many requests. Please try again later.")
                .jsonPath("$.path").isEqualTo("/api/bookings/123")
                .jsonPath("$.correlationId").isNotEmpty()
                .jsonPath("$.details.length()").isEqualTo(0)
                .returnResult();

        String generatedCorrelationId = exceeded.getResponseHeaders().getFirst("X-Correlation-Id");
        assertThat(generatedCorrelationId).isNotBlank();
        assertThat(new String(exceeded.getResponseBody(), StandardCharsets.UTF_8))
                .contains("\"correlationId\":\"" + generatedCorrelationId + "\"");

        // Independent user-202 still has full quota
        webTestClient.get()
                .uri("/api/bookings/123")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + user2Jwt)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-RateLimit-Remaining", "4");
    }

    @Test
    void healthAndJwksEndpointsRemainUnthrottled() {
        for (int i = 0; i < 10; i++) {
            webTestClient.get()
                    .uri("/.well-known/jwks.json")
                    .exchange()
                    .expectStatus().isOk()
                    .expectHeader().doesNotExist("X-RateLimit-Remaining");

            webTestClient.get()
                    .uri("/actuator/health")
                    .exchange()
                    .expectHeader().doesNotExist("X-RateLimit-Remaining")
                    .expectStatus().value(status -> assertThat(status).isNotEqualTo(429))
                    .expectBody()
                    .jsonPath("$.status").isNotEmpty()
                    .jsonPath("$.components").doesNotExist()
                    .jsonPath("$.details").doesNotExist();
        }
    }

    @Test
    void existing401And403SecurityBehaviorRemainsIntactWithCorrelationIds() throws Exception {
        String missingTokenCorrelationId = "sec-401-corr";
        webTestClient.get()
                .uri("/api/users/me")
                .header("X-Correlation-Id", missingTokenCorrelationId)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("X-Correlation-Id", missingTokenCorrelationId)
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.code").isEqualTo("TOKEN_INVALID")
                .jsonPath("$.path").isEqualTo("/api/users/me")
                .jsonPath("$.correlationId").isEqualTo(missingTokenCorrelationId);

        String passengerJwt = generateSignedJwt("passenger-1", List.of("PASSENGER"));
        String forbiddenCorrelationId = "sec-403-corr";
        webTestClient.get()
                .uri("/api/admin/metrics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + passengerJwt)
                .header("X-Correlation-Id", forbiddenCorrelationId)
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueEquals("X-Correlation-Id", forbiddenCorrelationId)
                .expectBody()
                .jsonPath("$.status").isEqualTo(403)
                .jsonPath("$.code").isEqualTo("FORBIDDEN")
                .jsonPath("$.path").isEqualTo("/api/admin/metrics")
                .jsonPath("$.correlationId").isEqualTo(forbiddenCorrelationId);

        String adminJwt = generateSignedJwt("admin-1", List.of("ADMIN"));
        String adminCorrelationId = "sec-admin-corr";
        webTestClient.get()
                .uri("/api/admin/metrics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                .header("X-Correlation-Id", adminCorrelationId)
                // Spoofed identity headers must be stripped and replaced from verified JWT claims
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Roles", "SUPERUSER")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/admin/metrics")
                .jsonPath("$.xUserId").isEqualTo("admin-1")
                .jsonPath("$.xUserRoles").isEqualTo("ADMIN")
                .jsonPath("$.xCorrelationId").isEqualTo(adminCorrelationId);

        // Invalid signature / malformed JWT must return 401 TOKEN_INVALID
        String invalidTokenCorrelationId = "sec-invalid-jwt-corr";
        webTestClient.get()
                .uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt + "tampered")
                .header("X-Correlation-Id", invalidTokenCorrelationId)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("X-Correlation-Id", invalidTokenCorrelationId)
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.code").isEqualTo("TOKEN_INVALID")
                .jsonPath("$.correlationId").isEqualTo(invalidTokenCorrelationId);

        // Wrong issuer JWT must also be rejected with 401 TOKEN_INVALID
        String wrongIssuerJwt = generateSignedJwt("wrong-issuer", "user-99", List.of("PASSENGER"));
        webTestClient.get()
                .uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuerJwt)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.code").isEqualTo("TOKEN_INVALID");
    }

    private void assertRouteRateLimit(
            RouteDefinition route,
            String expectedReplenishRate,
            String expectedBurstCapacity,
            String expectedKeyResolver) {
        assertThat(route).isNotNull();
        assertThat(route.getFilters()).hasSize(1);
        FilterDefinition filter = route.getFilters().get(0);
        assertThat(filter.getName()).isEqualTo("RequestRateLimiter");
        assertThat(filter.getArgs())
                .containsEntry("redis-rate-limiter.replenishRate", expectedReplenishRate)
                .containsEntry("redis-rate-limiter.burstCapacity", expectedBurstCapacity)
                .containsEntry("key-resolver", expectedKeyResolver);
    }

    private String generateSignedJwt(String subject, List<String> roles) throws Exception {
        return generateSignedJwt("tatkal-auth", subject, roles);
    }

    private String generateSignedJwt(String issuer, String subject, List<String> roles) throws Exception {
        String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"test-key-1\"}";
        long now = Instant.now().getEpochSecond();
        String rolesJson = roles.stream()
                .map(r -> "\"" + r + "\"")
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        String payloadJson = """
                {
                  "iss": "%s",
                  "sub": "%s",
                  "roles": [%s],
                  "iat": %d,
                  "exp": %d,
                  "jti": "%s"
                }
                """.formatted(issuer, subject, rolesJson, now, now + 900, UUID.randomUUID());

        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String unsigned = encoder.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));

        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(rsaPrivateKey);
        signature.update(unsigned.getBytes(StandardCharsets.UTF_8));
        return unsigned + "." + encoder.encodeToString(signature.sign());
    }
}
