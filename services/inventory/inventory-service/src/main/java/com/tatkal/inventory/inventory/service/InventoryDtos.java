package com.tatkal.inventory.inventory.service;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

public final class InventoryDtos {

    private InventoryDtos() {
    }

    public record HoldRequest(
            @NotNull Long bookingId,
            @NotNull Long trainRunId,
            @NotBlank String classCode,
            @Min(1) int fromStopSeq,
            @Min(2) int toStopSeq,
            @Min(1) @Max(4) int seatCount,
            @Min(1) @Max(600) Integer holdSeconds) {
    }

    public record AllocatedSeat(
            Long seatId,
            String coachNo,
            int seatNo,
            String berthType) {
    }

    public record HoldResponse(
            Long bookingId,
            String status,
            Instant holdExpiresAt,
            List<AllocatedSeat> seats) {
    }

    public record SeatGenerationSpec(Long seatId, String classCode) {
    }

    public record HoldCounts(long activeHolds, long bookedSeats) {
    }
}
