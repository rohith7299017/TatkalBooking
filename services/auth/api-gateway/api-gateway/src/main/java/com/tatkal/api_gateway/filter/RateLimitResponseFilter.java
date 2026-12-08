package com.tatkal.api_gateway.filter;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tatkal.api_gateway.exception.ErrorResponse;

import reactor.core.publisher.Mono;

/**
 * Converts gateway-generated HTTP 429 rate-limit responses (which otherwise complete
 * with an empty body in RequestRateLimiterGatewayFilterFactory) into standardized
 * ErrorResponse JSON payloads with Retry-After and preserved X-Correlation-Id headers.
 */
@Component
public class RateLimitResponseFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RateLimitResponseFilter.class);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    private static final String ERROR_CODE = "RATE_LIMITED";
    private static final String ERROR_MESSAGE = "Too many requests. Please try again later.";

    private final ObjectMapper objectMapper;

    public RateLimitResponseFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpResponse originalResponse = exchange.getResponse();

        ServerHttpResponseDecorator decoratedResponse = new ServerHttpResponseDecorator(originalResponse) {
            @Override
            public Mono<Void> setComplete() {
                HttpStatusCode statusCode = getDelegate().getStatusCode();
                if (statusCode != null
                        && statusCode.value() == HttpStatus.TOO_MANY_REQUESTS.value()
                        && !getDelegate().isCommitted()
                        && !ServerWebExchangeUtils.isAlreadyRouted(exchange)) {
                    return writeRateLimitedResponse(exchange, getDelegate());
                }
                return super.setComplete();
            }
        };

        return chain.filter(exchange.mutate().response(decoratedResponse).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    private Mono<Void> writeRateLimitedResponse(ServerWebExchange exchange, ServerHttpResponse response) {
        String path = exchange.getRequest().getURI().getPath();
        String correlationId = resolveAndPreserveCorrelationId(exchange, response);
        Long retryAfterSeconds = calculateRetryAfterSeconds(response.getHeaders());

        if (retryAfterSeconds != null) {
            response.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        }

        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        log.warn("Rate limit exceeded for request [{} {}] with correlationId [{}], retryAfter={}s",
                exchange.getRequest().getMethod(),
                path,
                correlationId,
                retryAfterSeconds);

        ErrorResponse error = new ErrorResponse(
                Instant.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                ERROR_CODE,
                ERROR_MESSAGE,
                path,
                correlationId,
                List.of());

        return Mono.fromCallable(() -> objectMapper.writeValueAsBytes(error))
                .flatMap(body -> response.writeWith(
                        Mono.just(response.bufferFactory().wrap(body))))
                .onErrorResume(serializationEx -> {
                    log.error("Failed to serialize 429 error response for request [{} {}] with correlationId [{}]",
                            exchange.getRequest().getMethod(),
                            path,
                            correlationId,
                            serializationEx);
                    return response.setComplete();
                });
    }

    private String resolveAndPreserveCorrelationId(ServerWebExchange exchange, ServerHttpResponse response) {
        String correlationId = response.getHeaders().getFirst(CORRELATION_ID_HEADER);
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER);
            if (correlationId != null && !correlationId.isBlank()) {
                response.getHeaders().set(CORRELATION_ID_HEADER, correlationId);
            }
        }
        return correlationId;
    }

    private Long calculateRetryAfterSeconds(HttpHeaders headers) {
        long replenishRate = parseLongHeader(headers.getFirst(RedisRateLimiter.REPLENISH_RATE_HEADER), -1L);
        if (replenishRate <= 0) {
            return null;
        }

        long remaining = Math.max(0L, parseLongHeader(headers.getFirst(RedisRateLimiter.REMAINING_HEADER), 0L));
        long requestedTokens = Math.max(1L,
                parseLongHeader(headers.getFirst(RedisRateLimiter.REQUESTED_TOKENS_HEADER), 1L));
        long deficit = Math.max(1L, requestedTokens - remaining);

        return (long) Math.ceil((double) deficit / replenishRate);
    }

    private long parseLongHeader(String value, long defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
