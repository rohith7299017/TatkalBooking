package com.tatkal.inventory.inventory.controller;

import com.tatkal.inventory.inventory.service.InventoryDtos.HoldRequest;
import com.tatkal.inventory.inventory.service.InventoryDtos.HoldResponse;
import com.tatkal.inventory.inventory.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/inventory/holds")
@Tag(name = "Internal Inventory", description = "Internal seat hold lifecycle endpoints called by booking-service (requires X-Internal-Api-Key)")
@SecurityRequirement(name = "internalApiKey")
public class InventoryInternalController {

    private final InventoryService inventoryService;

    public InventoryInternalController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping
    @Operation(summary = "Idempotently hold 1-4 seats across a segment for a bookingId")
    public ResponseEntity<HoldResponse> holdSeats(@Valid @RequestBody HoldRequest request) {
        HoldResponse response = inventoryService.holdSeats(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{bookingId}/confirm")
    @Operation(summary = "Confirm a live hold and mark its seat-legs BOOKED (idempotent)")
    public HoldResponse confirmHold(@PathVariable Long bookingId) {
        return inventoryService.confirmHold(bookingId);
    }

    @PostMapping("/{bookingId}/release")
    @Operation(summary = "Release a held or confirmed booking's seats back to AVAILABLE (always 204)")
    public ResponseEntity<Void> releaseHold(@PathVariable Long bookingId) {
        inventoryService.releaseHold(bookingId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{bookingId}")
    @Operation(summary = "Get current hold status and allocated seats for reconciliation/recovery")
    public HoldResponse getHold(@PathVariable Long bookingId) {
        return inventoryService.getHold(bookingId);
    }
}
