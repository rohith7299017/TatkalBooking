package com.tatkal.inventory.waitingroom.service;

import com.tatkal.inventory.catalog.entity.WindowStatus;
import com.tatkal.inventory.catalog.service.CatalogWindowService;
import com.tatkal.inventory.catalog.service.CatalogWindowService.WindowInfo;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.common.metrics.InventoryMetrics;
import com.tatkal.inventory.inventory.service.InventoryDtos;
import com.tatkal.inventory.inventory.service.InventoryService;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository.AdmittedEntry;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository.JoinScriptResult;
import com.tatkal.inventory.waitingroom.token.AdmissionTokenService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RedisWaitingRoomServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

    private WaitingRoomRedisRepository redisRepository;
    private CatalogWindowService windowService;
    private InventoryService inventoryService;
    private AdmissionTokenService tokenService;
    private SimpleMeterRegistry meterRegistry;
    private RedisWaitingRoomService service;

    @BeforeEach
    void setUp() {
        redisRepository = mock(WaitingRoomRedisRepository.class);
        windowService = mock(CatalogWindowService.class);
        inventoryService = mock(InventoryService.class);
        tokenService = mock(AdmissionTokenService.class);
        meterRegistry = new SimpleMeterRegistry();
        service = new RedisWaitingRoomService(
                redisRepository,
                windowService,
                inventoryService,
                tokenService,
                new InventoryMetrics(meterRegistry),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void joinBeforeWindowOpensReturns409WithOpensAtDetail() {
        Instant opensAt = NOW.plusSeconds(3600);
        when(windowService.getWindow(10L, "3A")).thenReturn(
                new WindowInfo(1L, 10L, "3A", WindowStatus.SCHEDULED, opensAt, opensAt.plusSeconds(7200), 5));

        assertThatThrownBy(() -> service.join("u1", 10L, "3a"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getErrorCode()).isEqualTo(ErrorCode.WINDOW_NOT_OPEN);
                    assertThat(apiEx.getDetails()).hasSize(1);
                    assertThat(apiEx.getDetails().getFirst().field()).isEqualTo("opensAt");
                    assertThat(apiEx.getDetails().getFirst().message()).isEqualTo(opensAt.toString());
                });
    }

    @Test
    void joinWhenClosedReturnsWindowClosed() {
        when(windowService.getWindow(10L, "3A")).thenReturn(
                new WindowInfo(1L, 10L, "3A", WindowStatus.CLOSED, NOW.minusSeconds(7200), NOW.minusSeconds(60), 5));

        assertThatThrownBy(() -> service.join("u1", 10L, "3A"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.WINDOW_CLOSED);
    }

    @Test
    void joinAndDuplicateJoinReturnWaitingWithEta() {
        when(windowService.getWindow(10L, "3A")).thenReturn(
                new WindowInfo(1L, 10L, "3A", WindowStatus.OPEN, NOW.minusSeconds(60), NOW.plusSeconds(3600), 10));
        when(redisRepository.executeJoin(10L, "3A", "u1"))
                .thenReturn(new JoinScriptResult("WAITING", 21L, 50L, null, true))
                .thenReturn(new JoinScriptResult("WAITING", 21L, 55L, null, false));

        WaitingRoomService.QueueStatusResponse first = service.join("u1", 10L, "3A");
        WaitingRoomService.QueueStatusResponse second = service.join("u1", 10L, "3A");

        assertThat(first.state()).isEqualTo(WaitingRoomService.QueueState.WAITING);
        assertThat(first.position()).isEqualTo(21L);
        assertThat(first.estimatedWaitSeconds()).isEqualTo(3L);
        assertThat(second.position()).isEqualTo(21L);
    }

    @Test
    void statusReturnsAdmittedWithTokenOrNotInQueue() {
        when(redisRepository.getAdmitted(10L, "3A", "u1"))
                .thenReturn(Optional.of(new AdmittedEntry("jwt-token", 120L)));
        WaitingRoomService.QueueStatusResponse admitted = service.status("u1", 10L, "3A");
        assertThat(admitted.state()).isEqualTo(WaitingRoomService.QueueState.ADMITTED);
        assertThat(admitted.admissionToken()).isEqualTo("jwt-token");
        assertThat(admitted.admissionExpiresAt()).isEqualTo(NOW.plusSeconds(120));

        when(redisRepository.getAdmitted(10L, "3A", "u2")).thenReturn(Optional.empty());
        when(redisRepository.getPositionOneBased(10L, "3A", "u2")).thenReturn(OptionalLong.empty());
        when(redisRepository.getQueueLength(10L, "3A")).thenReturn(4L);
        assertThat(service.status("u2", 10L, "3A").state()).isEqualTo(WaitingRoomService.QueueState.NOT_IN_QUEUE);
    }

    @Test
    void admitNextBatchGeneratesTokensBeforeExecutingLuaScript() {
        when(redisRepository.peekFront(10L, "3A", 2)).thenReturn(List.of("u1", "u2"));
        when(tokenService.issue("u1", 10L, "3A"))
                .thenReturn(new AdmissionTokenService.IssuedToken("tok1", NOW.plusSeconds(300), "j1"));
        when(tokenService.issue("u2", 10L, "3A"))
                .thenReturn(new AdmissionTokenService.IssuedToken("tok2", NOW.plusSeconds(300), "j2"));
        when(tokenService.getTtlSeconds()).thenReturn(300L);
        when(redisRepository.executeAdmitBatch(eq(10L), eq("3A"), eq(300L), anyList())).thenReturn(2);
        when(redisRepository.getQueueLength(10L, "3A")).thenReturn(0L);

        int admitted = service.admitNextBatch(10L, "3A", 2);

        assertThat(admitted).isEqualTo(2);
        assertThat(meterRegistry.get("waitingroom.admitted").counter().count()).isEqualTo(2.0);
    }

    @Test
    void redisFailureMapsTo503WaitingRoomUnavailable() {
        when(redisRepository.getAdmitted(10L, "3A", "u1"))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        assertThatThrownBy(() -> service.status("u1", 10L, "3A"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.WAITING_ROOM_UNAVAILABLE);
    }

    @Test
    void adminMetricsCombinesRedisAndInventoryCounts() {
        when(redisRepository.getQueueLength(10L, "3A")).thenReturn(15L);
        when(redisRepository.countAdmitted(10L, "3A")).thenReturn(8L);
        when(inventoryService.getCounts(10L, "3A")).thenReturn(new InventoryDtos.HoldCounts(3L, 12L));

        WaitingRoomService.AdminQueueMetricsResponse metrics = service.adminMetrics(10L, "3a");

        assertThat(metrics.queueLength()).isEqualTo(15L);
        assertThat(metrics.admittedCount()).isEqualTo(8L);
        assertThat(metrics.activeHolds()).isEqualTo(3L);
        assertThat(metrics.bookedSeats()).isEqualTo(12L);
    }
}
