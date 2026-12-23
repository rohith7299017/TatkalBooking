package com.tatkal.inventory.catalog.controller;

import com.tatkal.inventory.catalog.dto.CatalogDtos.DemoSeedResponse;
import com.tatkal.inventory.catalog.service.DemoDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("dev")
@RequestMapping("/api/catalog/admin/demo-data")
@Tag(name = "Demo Data (dev only)", description = "Seed or reset demo catalogue, inventory, and waiting-room state")
public class DemoDataController {

    private final DemoDataService demoDataService;

    public DemoDataController(DemoDataService demoDataService) {
        this.demoDataService = demoDataService;
    }

    @PostMapping("/seed")
    @Operation(summary = "Seed demo stations, trains, coaches, runs, windows, and seat inventory")
    public DemoSeedResponse seed() {
        return demoDataService.seed();
    }

    @PostMapping("/reset")
    @Operation(summary = "Reset all seats to AVAILABLE, clear seat_holds, and delete wr:* Redis keys")
    public ResponseEntity<Void> reset() {
        demoDataService.reset();
        return ResponseEntity.noContent().build();
    }
}
