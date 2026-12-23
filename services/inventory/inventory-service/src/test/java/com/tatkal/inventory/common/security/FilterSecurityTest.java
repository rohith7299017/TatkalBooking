package com.tatkal.inventory.common.security;

import com.tatkal.inventory.catalog.controller.CatalogAdminController;
import com.tatkal.inventory.catalog.controller.CatalogController;
import com.tatkal.inventory.catalog.controller.CatalogInternalController;
import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.StationResponse;
import com.tatkal.inventory.catalog.service.CatalogAdminService;
import com.tatkal.inventory.catalog.service.CatalogReadService;
import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.exception.GlobalExceptionHandler;
import com.tatkal.inventory.common.filter.CorrelationIdFilter;
import com.tatkal.inventory.common.filter.FilterErrorWriter;
import com.tatkal.inventory.common.filter.InternalApiKeyFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FilterSecurityTest {

    private static final String INTERNAL_KEY = "test-internal-secret";

    private MockMvc mockMvc;
    private CatalogReadService readService;
    private CatalogAdminService adminService;

    @BeforeEach
    void setUp() {
        readService = mock(CatalogReadService.class);
        adminService = mock(CatalogAdminService.class);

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
                        new CatalogController(readService),
                        new CatalogAdminController(adminService),
                        new CatalogInternalController(readService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(
                        new CorrelationIdFilter(),
                        new InternalApiKeyFilter(props, errorWriter),
                        new GatewayHeaderFilter(errorWriter))
                .build();
    }

    @Test
    void internalEndpointWithoutKeyReturns401WithApiErrorShapeAndCorrelationId() throws Exception {
        mockMvc.perform(get("/internal/catalog/fare")
                        .param("trainRunId", "1")
                        .param("classCode", "3A")
                        .param("fromStop", "1")
                        .param("toStop", "2")
                        .header("X-Correlation-Id", "corr-123"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-Id", "corr-123"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED_INTERNAL"))
                .andExpect(jsonPath("$.correlationId").value("corr-123"))
                .andExpect(jsonPath("$.path").value("/internal/catalog/fare"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void internalEndpointWithValidKeySucceeds() throws Exception {
        when(readService.getFareQuote(1L, "3A", 1, 2))
                .thenReturn(new FareQuoteResponse(
                        new BigDecimal("1155.00"),
                        new BigDecimal("346.50"),
                        new BigDecimal("1501.50"),
                        "INR"));

        mockMvc.perform(get("/internal/catalog/fare")
                        .param("trainRunId", "1")
                        .param("classCode", "3A")
                        .param("fromStop", "1")
                        .param("toStop", "2")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base").value(1155.00))
                .andExpect(jsonPath("$.tatkalCharge").value(346.50))
                .andExpect(jsonPath("$.total").value(1501.50));
    }

    @Test
    void adminEndpointRejectsMissingAndNonAdminRoles() throws Exception {
        mockMvc.perform(delete("/api/catalog/admin/stations/1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(delete("/api/catalog/admin/stations/1")
                        .header("X-User-Id", "42")
                        .header("X-User-Roles", "USER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(delete("/api/catalog/admin/stations/1")
                        .header("X-User-Id", "1")
                        .header("X-User-Roles", "USER,ADMIN"))
                .andExpect(status().isNoContent());
    }

    @Test
    void publicCatalogGetWorksWithoutIdentityHeaders() throws Exception {
        when(readService.searchStations("NDL"))
                .thenReturn(List.of(new StationResponse(1L, "NDLS", "New Delhi", "New Delhi")));

        mockMvc.perform(get("/api/catalog/stations").param("q", "NDL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("NDLS"))
                .andExpect(header().exists("X-Correlation-Id"));
    }
}
