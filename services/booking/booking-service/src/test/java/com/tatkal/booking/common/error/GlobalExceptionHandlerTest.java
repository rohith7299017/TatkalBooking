package com.tatkal.booking.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.tatkal.booking.common.filter.CorrelationIdFilter;
import com.tatkal.booking.common.filter.GatewayHeaderFilter;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.ProbeController.class)
@Import({
        GlobalExceptionHandler.class,
        CorrelationIdFilter.class,
        GatewayHeaderFilter.class,
        GlobalExceptionHandlerTest.ProbeController.class
})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsStandardErrorShapeForApiException() throws Exception {
        mockMvc.perform(get("/api/test/api-error")
                        .header(CorrelationIdFilter.HEADER_NAME, "corr-api-1")
                        .header(GatewayHeaderFilter.USER_ID_HEADER, "10")
                        .header(GatewayHeaderFilter.USER_ROLES_HEADER, "PASSENGER"))
                .andExpect(status().isConflict())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, "corr-api-1"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("WINDOW_CLOSED"))
                .andExpect(jsonPath("$.message").value("Booking window is closed"))
                .andExpect(jsonPath("$.path").value("/api/test/api-error"))
                .andExpect(jsonPath("$.correlationId").value("corr-api-1"))
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void returnsValidationFailedWithFieldDetails() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                        .header(GatewayHeaderFilter.USER_ID_HEADER, "10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0]").exists())
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void hidesInternalExceptionDetails() throws Exception {
        mockMvc.perform(get("/api/test/boom")
                        .header(GatewayHeaderFilter.USER_ID_HEADER, "10"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    record SamplePayload(@NotBlank(message = "must not be blank") String name) {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/api/test/api-error")
        String apiError() {
            throw new ApiException(ErrorCode.WINDOW_CLOSED, "Booking window is closed");
        }

        @PostMapping("/api/test/validate")
        String validate(@Valid @RequestBody SamplePayload payload) {
            return payload.name();
        }

        @GetMapping("/api/test/boom")
        String boom() {
            throw new RuntimeException("SQL syntax error near secret_table");
        }
    }
}
