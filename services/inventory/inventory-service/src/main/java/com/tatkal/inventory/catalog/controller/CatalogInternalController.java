package com.tatkal.inventory.catalog.controller;

import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.WindowSummary;
import com.tatkal.inventory.catalog.service.CatalogReadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/catalog")
@Tag(name = "Internal Catalog", description = "Internal endpoints called by booking-service (requires X-Internal-Api-Key)")
@SecurityRequirement(name = "internalApiKey")
public class CatalogInternalController {

    private final CatalogReadService readService;

    public CatalogInternalController(CatalogReadService readService) {
        this.readService = readService;
    }

    @GetMapping("/fare")
    @Operation(summary = "Calculate per-passenger fare quote (base, tatkalCharge, total) in INR")
    public FareQuoteResponse getFare(
            @RequestParam Long trainRunId,
            @RequestParam String classCode,
            @RequestParam int fromStop,
            @RequestParam int toStop) {
        return readService.getFareQuote(trainRunId, classCode, fromStop, toStop);
    }

    @GetMapping("/windows")
    @Operation(summary = "Get Tatkal window status, opensAt, and closesAt for a run and class")
    public WindowSummary getWindow(
            @RequestParam Long trainRunId,
            @RequestParam String classCode) {
        return readService.getWindowSummary(trainRunId, classCode);
    }
}
