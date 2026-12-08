package com.tatkal.api_gateway.filter;

import java.util.UUID;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdWebFilter implements WebFilter {

    private static final String CORRELATION_ID = "X-Correlation-Id";
    private static final Logger log = LoggerFactory.getLogger(CorrelationIdWebFilter.class);

    @Override
    public Mono<Void> filter(
            ServerWebExchange exchange,
            WebFilterChain chain) {

        // Check whether the request already contains a correlation ID
        String correlationId = exchange.getRequest()
                .getHeaders()
                .getFirst(CORRELATION_ID);

        // Generate a new ID if one does not exist
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = UUID.randomUUID().toString();
        }

        final String finalCorrelationId = correlationId;

        // Add correlation ID to the request
        ServerHttpRequest updatedRequest = exchange.getRequest()
                .mutate()
                .header(CORRELATION_ID, finalCorrelationId)
                .build();

        // Add correlation ID to the response
        exchange.getResponse()
                .getHeaders()
                .set(CORRELATION_ID, finalCorrelationId);

        // Continue processing the request
        return chain.filter(
                exchange.mutate()
                        .request(updatedRequest)
                        .build())
                .doOnEach(signal -> {

                    if (signal.isOnComplete() || signal.isOnError()) {

                        String id = signal.getContextView()
                                .getOrDefault(CORRELATION_ID, "UNKNOWN");

                        try {
                            MDC.put("correlationId", id);

                            if (signal.isOnError()) {
                                log.error("Request processing failed",
                                        signal.getThrowable());
                            } else {
                                log.info("Request processing completed");
                            }

                        } finally {
                            MDC.remove("correlationId");
                        }
                    }

                })
                .contextWrite(context -> context.put(CORRELATION_ID, finalCorrelationId));
    }
}