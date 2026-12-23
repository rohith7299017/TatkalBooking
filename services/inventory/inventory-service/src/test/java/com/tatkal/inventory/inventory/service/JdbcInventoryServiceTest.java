package com.tatkal.inventory.inventory.service;

import com.tatkal.inventory.catalog.service.CatalogSegmentService;
import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.common.metrics.InventoryMetrics;
import com.tatkal.inventory.inventory.repository.InventoryJdbcRepository;
import com.tatkal.inventory.inventory.repository.InventoryJdbcRepository.SeatHoldRow;
import com.tatkal.inventory.inventory.strategy.SeatAllocationStrategy;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JdbcInventoryServiceTest {

    private InventoryJdbcRepository repository;
    private CatalogSegmentService segmentService;
    private SeatAllocationStrategy blockingStrategy;
    private SeatAllocationStrategy skipLockedStrategy;
    private SimpleMeterRegistry meterRegistry;
    private TransactionStatus txStatus;
    private PlatformTransactionManager txManager;

    @BeforeEach
    void setUp() {
        repository = mock(InventoryJdbcRepository.class);
        segmentService = mock(CatalogSegmentService.class);
        blockingStrategy = mock(SeatAllocationStrategy.class);
        when(blockingStrategy.name()).thenReturn("BLOCKING_LOCK");
        skipLockedStrategy = mock(SeatAllocationStrategy.class);
        when(skipLockedStrategy.name()).thenReturn("SKIP_LOCKED");

        meterRegistry = new SimpleMeterRegistry();
        txStatus = spy(new SimpleTransactionStatus());
        txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(txStatus);
    }

    private JdbcInventoryService buildService(String strategyName) {
        AppProperties props = new AppProperties(
                "internal-key",
                "0123456789abcdef0123456789abcdef",
                300,
                "tatkal-inventory",
                300,
                600,
                strategyName,
                new AppProperties.Scheduling(false, 5000, 1000, 1000),
                new AppProperties.WaitingRoom(2000, 15000, 600000));
        return new JdbcInventoryService(
                repository,
                segmentService,
                List.of(blockingStrategy, skipLockedStrategy),
                props,
                new InventoryMetrics(meterRegistry),
                txManager);
    }

    @Test
    void holdSeatsUsesConfiguredStrategyAndPersistsHold() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        InventoryDtos.AllocatedSeat seat = new InventoryDtos.AllocatedSeat(11L, "B1", 1, "LB");
        Instant expiresAt = Instant.parse("2026-12-23T06:00:00Z");

        when(repository.findHold(501L)).thenReturn(Optional.empty());
        when(skipLockedStrategy.allocateSeats(501L, 10L, "3A", 1, 3, 1, 300)).thenReturn(List.of(seat));
        when(repository.insertHold(501L, 10L, "3A", 1, 3, 1, 300)).thenReturn(expiresAt);

        InventoryDtos.HoldResponse response = service.holdSeats(
                new InventoryDtos.HoldRequest(501L, 10L, "3a", 1, 3, 1, null));

        assertThat(response.bookingId()).isEqualTo(501L);
        assertThat(response.status()).isEqualTo("HELD");
        assertThat(response.holdExpiresAt()).isEqualTo(expiresAt);
        assertThat(response.seats()).containsExactly(seat);
        verify(blockingStrategy, never()).allocateSeats(any(), any(), any(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void holdSeatsSelectsBlockingLockStrategyWhenConfigured() {
        JdbcInventoryService service = buildService("BLOCKING_LOCK");
        assertThat(service.activeStrategy().name()).isEqualTo("BLOCKING_LOCK");
    }

    @Test
    void insufficientSeatsMarksTransactionRollbackOnly() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        when(repository.findHold(502L)).thenReturn(Optional.empty());
        when(skipLockedStrategy.allocateSeats(502L, 10L, "3A", 1, 4, 4, 300)).thenReturn(List.of());

        assertThatThrownBy(() -> service.holdSeats(new InventoryDtos.HoldRequest(502L, 10L, "3A", 1, 4, 4, 300)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_SEATS);

        verify(txStatus).setRollbackOnly();
        verify(repository, never()).insertHold(any(), any(), any(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void duplicateHoldRequestIsIdempotentAndHandlesRace() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        InventoryDtos.AllocatedSeat seat = new InventoryDtos.AllocatedSeat(11L, "B1", 1, "LB");
        SeatHoldRow existing = new SeatHoldRow(503L, 10L, "3A", 1, 3, 1, "HELD",
                Instant.parse("2026-12-23T06:00:00Z"));

        when(repository.findHold(503L)).thenReturn(Optional.empty(), Optional.of(existing));
        when(skipLockedStrategy.allocateSeats(503L, 10L, "3A", 1, 3, 1, 300)).thenReturn(List.of(seat));
        when(repository.insertHold(503L, 10L, "3A", 1, 3, 1, 300)).thenThrow(new DuplicateKeyException("dup"));
        when(repository.findSeatsByBookingId(503L)).thenReturn(List.of(seat));

        InventoryDtos.HoldResponse replay = service.holdSeats(
                new InventoryDtos.HoldRequest(503L, 10L, "3A", 1, 3, 1, 300));

        assertThat(replay.bookingId()).isEqualTo(503L);
        assertThat(replay.status()).isEqualTo("HELD");
        assertThat(replay.seats()).containsExactly(seat);
    }

    @Test
    void holdSeatsRejectsReleasedOrExpiredBookingId() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        SeatHoldRow released = new SeatHoldRow(504L, 10L, "3A", 1, 3, 1, "RELEASED",
                Instant.parse("2026-12-23T06:00:00Z"));
        when(repository.findHold(504L)).thenReturn(Optional.of(released));

        assertThatThrownBy(() -> service.holdSeats(new InventoryDtos.HoldRequest(504L, 10L, "3A", 1, 3, 1, 300)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOLD_NOT_ACTIVE);
    }

    @Test
    void confirmHoldHandlesLiveAlreadyConfirmedExpiredAndMissing() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        SeatHoldRow confirmed = new SeatHoldRow(600L, 10L, "3A", 1, 3, 1, "CONFIRMED",
                Instant.parse("2026-12-23T06:00:00Z"));
        when(repository.markHoldConfirmedIfLive(600L)).thenReturn(0);
        when(repository.findHold(600L)).thenReturn(Optional.of(confirmed));
        when(repository.findSeatsByBookingId(600L)).thenReturn(List.of());
        assertThat(service.confirmHold(600L).status()).isEqualTo("CONFIRMED");

        SeatHoldRow expired = new SeatHoldRow(601L, 10L, "3A", 1, 3, 1, "EXPIRED",
                Instant.parse("2026-12-23T04:00:00Z"));
        when(repository.markHoldConfirmedIfLive(601L)).thenReturn(0);
        when(repository.findHold(601L)).thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> service.confirmHold(601L))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOLD_EXPIRED);

        when(repository.markHoldConfirmedIfLive(602L)).thenReturn(0);
        when(repository.findHold(602L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.confirmHold(602L))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOLD_NOT_FOUND);
    }

    @Test
    void expireStaleHoldsMarksAndFreesEachExpiredBooking() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        when(repository.findExpiredHoldIdsForUpdate(200)).thenReturn(List.of(10L, 11L));
        when(repository.markHoldExpiredIfStillStale(10L)).thenReturn(1);
        when(repository.markHoldExpiredIfStillStale(11L)).thenReturn(0);

        int count = service.expireStaleHolds(200);

        assertThat(count).isEqualTo(1);
        verify(repository).freeHeldSeatsForBooking(10L);
        verify(repository, never()).freeHeldSeatsForBooking(11L);
        assertThat(meterRegistry.get("inventory.holds.expired").counter().count()).isEqualTo(1.0);
    }

    @Test
    void releaseHoldIsIdempotent() {
        JdbcInventoryService service = buildService("SKIP_LOCKED");
        when(repository.markHoldReleasedIfActive(700L)).thenReturn(1, 0);

        service.releaseHold(700L);
        service.releaseHold(700L);

        verify(repository, times(1)).freeSeatsForBooking(700L);
        assertThat(meterRegistry.get("inventory.holds.released").counter().count()).isEqualTo(1.0);
    }
}
