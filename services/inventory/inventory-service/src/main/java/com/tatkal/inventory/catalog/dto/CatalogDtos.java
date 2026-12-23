package com.tatkal.inventory.catalog.dto;

import com.tatkal.inventory.catalog.entity.WindowStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record StationRequest(
            @NotBlank @Size(max = 16) String code,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 100) String city) {
    }

    public record StationResponse(Long id, String code, String name, String city) {
    }

    public record StopRequest(
            @NotNull Long stationId,
            @Min(1) int stopSeq,
            @Min(0) int arrivalMin,
            @Min(0) int departureMin,
            @Min(0) int distanceKm) {
    }

    public record TrainRequest(
            @NotBlank @Size(max = 16) String number,
            @NotBlank @Size(max = 150) String name,
            Boolean active,
            @NotEmpty @Valid List<StopRequest> stops) {
    }

    public record StopResponse(
            int stopSeq,
            Long stationId,
            String stationCode,
            String stationName,
            String city,
            int arrivalMin,
            int departureMin,
            int distanceKm) {
    }

    public record TrainResponse(
            Long id,
            String number,
            String name,
            boolean active,
            List<StopResponse> stops) {
    }

    public record CoachRequest(
            @NotBlank @Size(max = 16) String coachNo,
            @NotBlank @Size(max = 8) String classCode,
            @Min(1) @Max(200) int seatCount) {
    }

    public record CoachResponse(Long id, Long trainId, String coachNo, String classCode, int seatCount) {
    }

    public record TrainRunRequest(
            @NotNull Long trainId,
            @NotNull LocalDate runDate,
            LocalTime departureTime) {
    }

    public record WindowRequest(
            @NotBlank @Size(max = 8) String classCode,
            @NotNull Instant opensAt,
            @NotNull Instant closesAt,
            @Min(1) @Max(10000) int admitRatePerSec) {
    }

    public record WindowResponse(
            Long id,
            Long trainRunId,
            String classCode,
            WindowStatus status,
            Instant opensAt,
            Instant closesAt,
            int admitRatePerSec) {
    }

    public record ClassFareRequest(
            @NotNull @DecimalMin("0.00") BigDecimal baseFare,
            @NotNull @DecimalMin("0.00") BigDecimal perKm,
            @NotNull @DecimalMin("0.00") @DecimalMax("200.00") BigDecimal tatkalPct) {
    }

    public record ClassFareResponse(String classCode, BigDecimal baseFare, BigDecimal perKm, BigDecimal tatkalPct) {
    }

    public record FareQuoteResponse(BigDecimal base, BigDecimal tatkalCharge, BigDecimal total, String currency) {
    }

    public record WindowSummary(WindowStatus status, Instant opensAt, Instant closesAt) {
    }

    public record ClassAvailability(
            String classCode,
            int availableSeats,
            BigDecimal fare,
            WindowSummary window) {
    }

    public record TrainSearchResult(
            Long trainRunId,
            String trainNumber,
            String trainName,
            LocalDate runDate,
            int fromStopSeq,
            int toStopSeq,
            String departureTime,
            String arrivalTime,
            int durationMinutes,
            List<ClassAvailability> classes) {
    }

    public record TrainRunDetailResponse(
            Long trainRunId,
            Long trainId,
            String trainNumber,
            String trainName,
            LocalDate runDate,
            LocalTime departureTime,
            List<StopResponse> stops,
            List<WindowResponse> windows) {
    }

    public record SeatStatusResponse(Long seatId, int seatNo, String berthType, boolean available) {
    }

    public record CoachSeatMapResponse(String coachNo, String classCode, List<SeatStatusResponse> seats) {
    }

    public record SeatMapResponse(
            Long trainRunId,
            String classCode,
            int fromStopSeq,
            int toStopSeq,
            List<CoachSeatMapResponse> coaches) {
    }

    public record GenerateInventoryResponse(Long trainRunId, int rowsInserted) {
    }

    public record DemoSeedResponse(int stations, int trains, int runs, int windows, int inventoryRows) {
    }
}
