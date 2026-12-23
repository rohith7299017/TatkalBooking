package com.tatkal.inventory.common.filter;

import com.tatkal.inventory.common.exception.ApiError;
import com.tatkal.inventory.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Writes the standard ApiError JSON body from servlet filters (outside @RestControllerAdvice).
 */
@Component
public class FilterErrorWriter {

    private final JsonMapper jsonMapper;

    public FilterErrorWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(HttpServletRequest request,
                      HttpServletResponse response,
                      ErrorCode code,
                      String message) throws IOException {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId == null) {
            correlationId = request.getHeader(CorrelationIdFilter.HEADER_NAME);
        }
        ApiError error = new ApiError(
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                code.status().value(),
                code.name(),
                message,
                request.getRequestURI(),
                correlationId,
                List.of());
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(jsonMapper.writeValueAsString(error));
    }
}
