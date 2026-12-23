package com.tatkal.inventory.waitingroom.controller;

import com.tatkal.inventory.waitingroom.service.WaitingRoomService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService.AdminQueueMetricsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/queue/admin")
@Tag(name = "Waiting Room Admin", description = "Live queue and inventory metrics (requires ADMIN role)")
public class WaitingRoomAdminController {

    private final WaitingRoomService waitingRoomService;

    public WaitingRoomAdminController(WaitingRoomService waitingRoomService) {
        this.waitingRoomService = waitingRoomService;
    }

    @GetMapping("/metrics")
    @Operation(summary = "Get queue length, admitted count, active holds, and booked seats")
    public AdminQueueMetricsResponse metrics(@RequestParam Long trainRunId,
                                             @RequestParam String classCode) {
        return waitingRoomService.adminMetrics(trainRunId, classCode);
    }
}
