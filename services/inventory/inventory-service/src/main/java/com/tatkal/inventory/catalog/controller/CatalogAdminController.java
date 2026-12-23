package com.tatkal.inventory.catalog.controller;

import com.tatkal.inventory.catalog.dto.CatalogDtos.*;
import com.tatkal.inventory.catalog.service.CatalogAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/catalog/admin")
@Tag(name = "Catalog Admin", description = "Admin management endpoints (requires ADMIN role)")
public class CatalogAdminController {

    private final CatalogAdminService adminService;

    public CatalogAdminController(CatalogAdminService adminService) {
        this.adminService = adminService;
    }

    @PostMapping("/stations")
    @Operation(summary = "Create a station")
    public ResponseEntity<StationResponse> createStation(@Valid @RequestBody StationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.createStation(request));
    }

    @PutMapping("/stations/{id}")
    @Operation(summary = "Update a station")
    public StationResponse updateStation(@PathVariable Long id, @Valid @RequestBody StationRequest request) {
        return adminService.updateStation(id, request);
    }

    @DeleteMapping("/stations/{id}")
    @Operation(summary = "Delete a station")
    public ResponseEntity<Void> deleteStation(@PathVariable Long id) {
        adminService.deleteStation(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/trains")
    @Operation(summary = "Create a train with ordered stops")
    public ResponseEntity<TrainResponse> createTrain(@Valid @RequestBody TrainRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.createTrain(request));
    }

    @PutMapping("/trains/{id}")
    @Operation(summary = "Update a train and its stops")
    public TrainResponse updateTrain(@PathVariable Long id, @Valid @RequestBody TrainRequest request) {
        return adminService.updateTrain(id, request);
    }

    @PostMapping("/trains/{id}/coaches")
    @Operation(summary = "Add a coach to a train and generate its seats")
    public ResponseEntity<CoachResponse> addCoach(@PathVariable Long id, @Valid @RequestBody CoachRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.addCoach(id, request));
    }

    @PostMapping("/train-runs")
    @Operation(summary = "Create a scheduled run for a train")
    public ResponseEntity<TrainRunDetailResponse> createTrainRun(@Valid @RequestBody TrainRunRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.createTrainRun(request));
    }

    @PostMapping("/train-runs/{id}/windows")
    @Operation(summary = "Create or update a Tatkal booking window for a run and class")
    public ResponseEntity<WindowResponse> createWindow(@PathVariable Long id,
                                                       @Valid @RequestBody WindowRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.createOrUpdateWindow(id, request));
    }

    @PostMapping("/windows/{id}/open-now")
    @Operation(summary = "Force-open a Tatkal window immediately")
    public WindowResponse openWindowNow(@PathVariable Long id) {
        return adminService.openWindowNow(id);
    }

    @PostMapping("/windows/{id}/close-now")
    @Operation(summary = "Force-close a Tatkal window immediately")
    public WindowResponse closeWindowNow(@PathVariable Long id) {
        return adminService.closeWindowNow(id);
    }

    @PutMapping("/class-fares/{classCode}")
    @Operation(summary = "Create or update fare formula parameters for a class")
    public ClassFareResponse upsertClassFare(@PathVariable String classCode,
                                             @Valid @RequestBody ClassFareRequest request) {
        return adminService.upsertClassFare(classCode, request);
    }

    @PostMapping("/train-runs/{id}/generate-inventory")
    @Operation(summary = "Idempotently generate seat_inventory rows for all seats and legs of a run")
    public GenerateInventoryResponse generateInventory(@PathVariable Long id) {
        return adminService.generateInventoryForRun(id);
    }
}
