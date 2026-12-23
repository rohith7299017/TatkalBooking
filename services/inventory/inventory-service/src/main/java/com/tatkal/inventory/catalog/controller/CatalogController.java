package com.tatkal.inventory.catalog.controller;

import com.tatkal.inventory.catalog.dto.CatalogDtos.SeatMapResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.StationResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.TrainRunDetailResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.TrainSearchResult;
import com.tatkal.inventory.catalog.service.CatalogReadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/catalog")
@Tag(name = "Catalog", description = "Public train, station, schedule, and seatmap lookup endpoints")
public class CatalogController {

    private final CatalogReadService readService;

    public CatalogController(CatalogReadService readService) {
        this.readService = readService;
    }

    @GetMapping("/stations")
    @Operation(summary = "Search stations by code, name, or city (max 20 results)")
    public List<StationResponse> searchStations(@RequestParam(name = "q", required = false, defaultValue = "") String query) {
        return readService.searchStations(query);
    }

    @GetMapping("/trains/search")
    @Operation(summary = "Search active train runs between two station codes for a date")
    public List<TrainSearchResult> searchTrains(
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return readService.searchTrains(from, to, date);
    }

    @GetMapping("/train-runs/{trainRunId}")
    @Operation(summary = "Get train run details including stops and Tatkal windows")
    public TrainRunDetailResponse getTrainRun(@PathVariable Long trainRunId) {
        return readService.getTrainRun(trainRunId);
    }

    @GetMapping("/train-runs/{trainRunId}/seatmap")
    @Operation(summary = "Get coaches and seats with availability flags for a segment")
    public SeatMapResponse getSeatMap(
            @PathVariable Long trainRunId,
            @RequestParam String classCode,
            @RequestParam int fromStop,
            @RequestParam int toStop) {
        return readService.getSeatMap(trainRunId, classCode, fromStop, toStop);
    }
}
