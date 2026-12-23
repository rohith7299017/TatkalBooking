package com.tatkal.inventory.common.security;

import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.exception.GlobalExceptionHandler;
import com.tatkal.inventory.common.filter.CorrelationIdFilter;
import com.tatkal.inventory.common.filter.FilterErrorWriter;
import com.tatkal.inventory.common.filter.InternalApiKeyFilter;
import com.tatkal.inventory.inventory.controller.InventoryInternalController;
import com.tatkal.inventory.inventory.service.InventoryDtos;
import com.tatkal.inventory.inventory.service.InventoryService;
import com.tatkal.inventory.waitingroom.controller.WaitingRoomAdminController;
import com.tatkal.inventory.waitingroom.controller.WaitingRoomController;
import com.tatkal.inventory.waitingroom.service.QueueSseService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InventoryAndQueueControllerTest {

    private static final String INTERNAL_KEY = "internal-secret";

    private MockMvc mockMvc;
    private InventoryService inventoryService;
    private WaitingRoomService waitingRoomService;

    @BeforeEach
    void setUp() {
        inventoryService = mock(InventoryService.class);
        waitingRoomService = mock(WaitingRoomService.class);
        QueueSseService sseService = mock(QueueSseService.class);

        AppProperties props = new AppProperties(
                INTERNAL_KEY,
                "0123456789abcdef0123456789abcdef",
                300,
                "tatkal-inventory",
                300,
                600,
                "SKIP_LOCKED",
                new AppProperties.Scheduling(false, 5000, 1000, 1000),
                new AppProperties.WaitingRoom(2000, 15000, 600000));
        FilterErrorWriter errorWriter = new FilterErrorWriter(JsonMapper.builder().build());

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new InventoryInternalController(inventoryService),
                        new WaitingRoomController(waitingRoomService, sseService),
                        new WaitingRoomAdminController(waitingRoomService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(
                        new CorrelationIdFilter(),
                        new InternalApiKeyFilter(props, errorWriter),
                        new GatewayHeaderFilter(errorWriter))
                .build();
    }

    @Test
    void internalHoldLifecycleRequiresApiKeyAndReturnsExpectedStatuses() throws Exception {
        String body = """
                {"bookingId":501,"trainRunId":10,"classCode":"3A","fromStopSeq":1,"toStopSeq":4,"seatCount":2}
                """;
        mockMvc.perform(post("/internal/inventory/holds").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED_INTERNAL"));

        when(inventoryService.holdSeats(any())).thenReturn(new InventoryDtos.HoldResponse(
                501L, "HELD", Instant.parse("2026-12-23T06:00:00Z"),
                List.of(new InventoryDtos.AllocatedSeat(1L, "B1", 1, "LB"))));

        mockMvc.perform(post("/internal/inventory/holds")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId").value(501))
                .andExpect(jsonPath("$.status").value("HELD"));

        when(inventoryService.confirmHold(501L)).thenReturn(new InventoryDtos.HoldResponse(
                501L, "CONFIRMED", Instant.parse("2026-12-23T06:00:00Z"), List.of()));

        mockMvc.perform(post("/internal/inventory/holds/501/confirm")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(post("/internal/inventory/holds/501/release")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isNoContent());

        // Validation: seatCount > 4 rejected
        String invalid = """
                {"bookingId":502,"trainRunId":10,"classCode":"3A","fromStopSeq":1,"toStopSeq":4,"seatCount":5}
                """;
        mockMvc.perform(post("/internal/inventory/holds")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void queueEndpointsEnforceUserAndAdminHeaders() throws Exception {
        mockMvc.perform(get("/api/queue/status").param("trainRunId", "10").param("classCode", "3A"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        when(waitingRoomService.join("42", 10L, "3A")).thenReturn(
                new WaitingRoomService.QueueStatusResponse(
                        WaitingRoomService.QueueState.WAITING, 1L, 1L, 1L, null, null));

        mockMvc.perform(post("/api/queue/join")
                        .header("X-User-Id", "42")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trainRunId\":10,\"classCode\":\"3A\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("WAITING"))
                .andExpect(jsonPath("$.position").value(1));

        mockMvc.perform(delete("/api/queue/leave")
                        .header("X-User-Id", "42")
                        .param("trainRunId", "10")
                        .param("classCode", "3A"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/queue/admin/metrics")
                        .header("X-User-Id", "42")
                        .header("X-User-Roles", "USER")
                        .param("trainRunId", "10")
                        .param("classCode", "3A"))
                .andExpect(status().isForbidden());

        when(waitingRoomService.adminMetrics(10L, "3A")).thenReturn(
                new WaitingRoomService.AdminQueueMetricsResponse(10L, "3A", 5, 2, 1, 10));

        mockMvc.perform(get("/api/queue/admin/metrics")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "ADMIN")
                        .param("trainRunId", "10")
                        .param("classCode", "3A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queueLength").value(5))
                .andExpect(jsonPath("$.bookedSeats").value(10));
    }
}
