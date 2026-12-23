package com.tatkal.inventory.inventory.service;

import com.tatkal.inventory.catalog.service.CatalogSegmentService;
import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.common.metrics.InventoryMetrics;
import com.tatkal.inventory.inventory.repository.InventoryJdbcRepository;
import com.tatkal.inventory.inventory.repository.InventoryJdbcRepository.SeatHoldRow;
import com.tatkal.inventory.inventory.strategy.SeatAllocationStrategy;
import com.tatkal.inventory.inventory.strategy.SkipLockedAllocationStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * JdbcTemplate-backed inventory service (no JPA entities on the inventory hot path).
 * Implements M4 generation/availability, M5 BLOCKING_LOCK, M6 SKIP_LOCKED, and M7 expiry sweeping.
 */
@Service
public class JdbcInventoryService implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(JdbcInventoryService.class);

    private final InventoryJdbcRepository repository;
    private final CatalogSegmentService catalogSegmentService;
    private final Map<String, SeatAllocationStrategy> strategies;
    private final AppProperties properties;
    private final InventoryMetrics metrics;
    private final TransactionTemplate readCommittedTx;

    public JdbcInventoryService(InventoryJdbcRepository repository,
                                CatalogSegmentService catalogSegmentService,
                                List<SeatAllocationStrategy> strategyList,
                                AppProperties properties,
                                InventoryMetrics metrics,
                                PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.catalogSegmentService = catalogSegmentService;
        this.strategies = strategyList.stream()
                .collect(Collectors.toMap(
                        s -> s.name().toUpperCase(Locale.ROOT),
                        Function.identity()));
        this.properties = properties;
        this.metrics = metrics;
        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    @Transactional
    public int generateInventory(Long trainRunId, List<InventoryDtos.SeatGenerationSpec> seats, int maxStopSeq) {
        return repository.batchInsertInventory(trainRunId, seats, maxStopSeq);
    }

    @Override
    @Transactional(readOnly = true)
    public int countAvailableSeats(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        return repository.countAvailableSeats(trainRunId, classCode, fromStopSeq, toStopSeq);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findAvailableSeatIds(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq) {
        return repository.findAvailableSeatIds(trainRunId, classCode, fromStopSeq, toStopSeq);
    }

    @Override
    public InventoryDtos.HoldResponse holdSeats(InventoryDtos.HoldRequest request) {
        long startNanos = System.nanoTime();
        String classCode = request.classCode().trim().toUpperCase(Locale.ROOT);
        SeatAllocationStrategy strategy = activeStrategy();

        if (request.fromStopSeq() < 1 || request.toStopSeq() <= request.fromStopSeq()) {
            metrics.recordHoldOutcome("invalid_segment", strategy.name(), elapsed(startNanos));
            throw new ApiException(ErrorCode.INVALID_SEGMENT, "fromStopSeq must be less than toStopSeq and >= 1");
        }
        int holdSeconds = resolveHoldSeconds(request.holdSeconds());
        catalogSegmentService.validateRunSegment(request.trainRunId(), request.fromStopSeq(), request.toStopSeq());

        try {
            InventoryDtos.HoldResponse response = readCommittedTx.execute(status -> {
                Optional<SeatHoldRow> existingOpt = repository.findHold(request.bookingId());
                if (existingOpt.isPresent()) {
                    return handleExistingHold(existingOpt.get(), strategy.name(), startNanos);
                }

                List<InventoryDtos.AllocatedSeat> allocated = strategy.allocateSeats(
                        request.bookingId(),
                        request.trainRunId(),
                        classCode,
                        request.fromStopSeq(),
                        request.toStopSeq(),
                        request.seatCount(),
                        holdSeconds);
                if (allocated.isEmpty()) {
                    // Roll back any partial updates performed during candidate rounds.
                    status.setRollbackOnly();
                    metrics.recordHoldOutcome("insufficient_seats", strategy.name(), elapsed(startNanos));
                    throw new ApiException(ErrorCode.INSUFFICIENT_SEATS, "Insufficient seats available for the requested segment");
                }

                Instant expiresAt = repository.insertHold(
                        request.bookingId(),
                        request.trainRunId(),
                        classCode,
                        request.fromStopSeq(),
                        request.toStopSeq(),
                        request.seatCount(),
                        holdSeconds);
                metrics.recordHoldOutcome("held", strategy.name(), elapsed(startNanos));
                return new InventoryDtos.HoldResponse(request.bookingId(), "HELD", expiresAt, allocated);
            });
            return response;
        } catch (DuplicateKeyException dup) {
            // Concurrent duplicate request for the same bookingId raced on seat_holds PK:
            // the transaction rolled back its seat updates; re-read the winning hold.
            SeatHoldRow winner = repository.findHold(request.bookingId())
                    .orElseThrow(() -> dup);
            return handleExistingHold(winner, strategy.name(), startNanos);
        }
    }

    @Override
    public InventoryDtos.HoldResponse confirmHold(Long bookingId) {
        return readCommittedTx.execute(status -> {
            int updated = repository.markHoldConfirmedIfLive(bookingId);
            if (updated == 1) {
                repository.markSeatsBooked(bookingId);
                SeatHoldRow row = repository.findHold(bookingId)
                        .orElseThrow(() -> new ApiException(ErrorCode.HOLD_NOT_FOUND, "Hold not found"));
                metrics.recordConfirmOutcome("confirmed");
                return new InventoryDtos.HoldResponse(
                        bookingId, "CONFIRMED", row.holdExpiresAt(), repository.findSeatsByBookingId(bookingId));
            }

            SeatHoldRow existing = repository.findHold(bookingId).orElse(null);
            if (existing == null) {
                metrics.recordConfirmOutcome("not_found");
                throw new ApiException(ErrorCode.HOLD_NOT_FOUND, "Hold not found for bookingId: " + bookingId);
            }
            if ("CONFIRMED".equals(existing.status())) {
                metrics.recordConfirmOutcome("already_confirmed");
                return new InventoryDtos.HoldResponse(
                        bookingId, "CONFIRMED", existing.holdExpiresAt(), repository.findSeatsByBookingId(bookingId));
            }
            if ("RELEASED".equals(existing.status())) {
                metrics.recordConfirmOutcome("hold_not_active");
                throw new ApiException(ErrorCode.HOLD_NOT_ACTIVE, "Hold has already been released");
            }
            // Either already EXPIRED or still HELD but past NOW() on the DB clock.
            metrics.recordConfirmOutcome("expired");
            throw new ApiException(ErrorCode.HOLD_EXPIRED, "Hold has expired");
        });
    }

    @Override
    public void releaseHold(Long bookingId) {
        readCommittedTx.executeWithoutResult(status -> {
            int updated = repository.markHoldReleasedIfActive(bookingId);
            if (updated == 1) {
                repository.freeSeatsForBooking(bookingId);
                metrics.recordRelease();
            }
        });
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryDtos.HoldResponse getHold(Long bookingId) {
        SeatHoldRow row = repository.findHold(bookingId)
                .orElseThrow(() -> new ApiException(ErrorCode.HOLD_NOT_FOUND, "Hold not found for bookingId: " + bookingId));
        return new InventoryDtos.HoldResponse(
                row.bookingId(),
                row.status(),
                row.holdExpiresAt(),
                repository.findSeatsByBookingId(bookingId));
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryDtos.HoldCounts getCounts(Long trainRunId, String classCode) {
        return repository.getCounts(trainRunId, classCode);
    }

    @Override
    public int expireStaleHolds(int batchSize) {
        Integer expiredCount = readCommittedTx.execute(status -> {
            List<Long> expiredIds = repository.findExpiredHoldIdsForUpdate(batchSize);
            int expired = 0;
            for (Long bookingId : expiredIds) {
                if (repository.markHoldExpiredIfStillStale(bookingId) == 1) {
                    repository.freeHeldSeatsForBooking(bookingId);
                    expired++;
                }
            }
            return expired;
        });
        int count = expiredCount == null ? 0 : expiredCount;
        if (count > 0) {
            metrics.recordExpiredHolds(count);
            log.info("Expired {} stale seat holds", count);
        }
        return count;
    }

    @Override
    @Transactional
    public void resetAllInventory() {
        repository.resetAll();
    }

    public SeatAllocationStrategy activeStrategy() {
        String configured = properties.allocationStrategy();
        String key = (configured == null || configured.isBlank())
                ? SkipLockedAllocationStrategy.NAME
                : configured.trim().toUpperCase(Locale.ROOT);
        SeatAllocationStrategy strategy = strategies.get(key);
        if (strategy == null) {
            throw new IllegalStateException("Unknown ALLOCATION_STRATEGY: " + key + " (expected BLOCKING_LOCK or SKIP_LOCKED)");
        }
        return strategy;
    }

    private InventoryDtos.HoldResponse handleExistingHold(SeatHoldRow existing, String strategyName, long startNanos) {
        if ("HELD".equals(existing.status()) || "CONFIRMED".equals(existing.status())) {
            metrics.recordHoldOutcome("idempotent_replay", strategyName, elapsed(startNanos));
            return new InventoryDtos.HoldResponse(
                    existing.bookingId(),
                    existing.status(),
                    existing.holdExpiresAt(),
                    repository.findSeatsByBookingId(existing.bookingId()));
        }
        metrics.recordHoldOutcome("hold_not_active", strategyName, elapsed(startNanos));
        throw new ApiException(ErrorCode.HOLD_NOT_ACTIVE,
                "Booking hold is no longer active (status=" + existing.status() + ")");
    }

    private int resolveHoldSeconds(Integer requested) {
        int defaultHold = properties.holdSeconds() > 0 ? properties.holdSeconds() : 300;
        int maxHold = properties.maxHoldSeconds() > 0 ? properties.maxHoldSeconds() : 600;
        int effective = requested == null ? defaultHold : requested;
        if (effective < 1 || effective > maxHold) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "holdSeconds must be between 1 and " + maxHold);
        }
        return effective;
    }

    private static Duration elapsed(long startNanos) {
        return Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos));
    }
}
