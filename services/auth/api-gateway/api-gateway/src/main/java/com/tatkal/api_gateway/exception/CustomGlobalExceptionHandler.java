package com.tatkal.api_gateway.exception;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import com.fasterxml.jackson.databind.ObjectMapper;

import reactor.core.publisher.Mono;

@Component
@Order(-2)
public class CustomGlobalExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(CustomGlobalExceptionHandler.class);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    private static final String ERROR_CODE = "INTERNAL_ERROR";
    private static final String ERROR_MESSAGE = "An unexpected error occurred";

    private final ObjectMapper objectMapper;

    public CustomGlobalExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {

        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        if (ex instanceof ResponseStatusException rse
                && rse.getStatusCode().value() != HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            return Mono.error(ex);
        }

        String path = exchange.getRequest().getURI().getPath();
        String correlationId = resolveCorrelationId(exchange);

        log.error("Unhandled exception for request [{} {}] with correlationId [{}]",
                exchange.getRequest().getMethod(),
                path,
                correlationId,
                ex);

        ErrorResponse error = new ErrorResponse(
                Instant.now(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                ERROR_CODE,
                ERROR_MESSAGE,
                path,
                correlationId,
                List.of());

        exchange.getResponse().setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);

        return Mono.fromCallable(() -> objectMapper.writeValueAsBytes(error))
                .flatMap(body -> exchange.getResponse().writeWith(
                        Mono.just(exchange.getResponse().bufferFactory().wrap(body))))
                .onErrorResume(serializationEx -> {
                    log.error("Failed to serialize error response for request [{} {}] with correlationId [{}]",
                            exchange.getRequest().getMethod(),
                            path,
                            correlationId,
                            serializationEx);
                    return exchange.getResponse().setComplete();
                });
    }

    private String resolveCorrelationId(ServerWebExchange exchange) {
        String correlationId = exchange.getResponse()
                .getHeaders()
                .getFirst(CORRELATION_ID_HEADER);

        if (correlationId == null || correlationId.isBlank()) {
            correlationId = exchange.getRequest()
                    .getHeaders()
                    .getFirst(CORRELATION_ID_HEADER);
        }

        return correlationId;
    }
}
