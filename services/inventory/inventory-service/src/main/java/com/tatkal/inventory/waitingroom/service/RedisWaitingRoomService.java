package com.tatkal.inventory.waitingroom.service;

import com.tatkal.inventory.catalog.entity.WindowStatus;
import com.tatkal.inventory.catalog.service.CatalogWindowService;
import com.tatkal.inventory.common.exception.ApiError;
import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.common.metrics.InventoryMetrics;
import com.tatkal.inventory.inventory.service.InventoryDtos;
import com.tatkal.inventory.inventory.service.InventoryService;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository.AdmittedEntry;
import com.tatkal.inventory.waitingroom.redis.WaitingRoomRedisRepository.JoinScriptResult;
import com.tatkal.inventory.waitingroom.token.AdmissionTokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class RedisWaitingRoomService implements WaitingRoomService {

    private static final Logger log = LoggerFactory.getLogger(RedisWaitingRoomService.class);

    private final WaitingRoomRedisRepository redisRepository;
    private final CatalogWindowService catalogWindowService;
    private final InventoryService inventoryService;
    private final AdmissionTokenService tokenService;
    private final InventoryMetrics metrics;
    private final Clock clock;

    public RedisWaitingRoomService(WaitingRoomRedisRepository redisRepository,
                                   CatalogWindowService catalogWindowService,
                                   InventoryService inventoryService,
                                   AdmissionTokenService tokenService,
                                   InventoryMetrics metrics,
                                   Clock clock) {
        this.redisRepository = redisRepository;
        this.catalogWindowService = catalogWindowService;
        this.inventoryService = inventoryService;
        this.tokenService = tokenService;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    public QueueStatusResponse join(String userId, Long trainRunId, String classCode) {
        String normalizedClass = normalizeClass(classCode);
        CatalogWindowService.WindowInfo window = catalogWindowService.getWindow(trainRunId, normalizedClass);
        if (window.status() == WindowStatus.SCHEDULED) {
            throw new ApiException(
                    ErrorCode.WINDOW_NOT_OPEN,
                    "Tatkal booking window has not opened yet",
                    List.of(new ApiError.FieldDetail("opensAt", window.opensAt().toString())));
        }
        if (window.status() == WindowStatus.CLOSED) {
            throw new ApiException(ErrorCode.WINDOW_CLOSED, "Tatkal booking window is closed");
        }

        try {
            JoinScriptResult result = redisRepository.executeJoin(trainRunId, normalizedClass, userId);
            if ("ADMITTED".equals(result.state())) {
                metrics.recordQueueJoin("already_admitted");
                Instant expiresAt = clock.instant().plusSeconds(Math.max(0L, result.value()));
                return new QueueStatusResponse(QueueState.ADMITTED, null, 0L, 0L, result.token(), expiresAt);
            }
            metrics.recordQueueJoin(result.newlyJoined() ? "queued" : "already_queued");
            metrics.updateQueueLength(trainRunId, normalizedClass, result.queueLength());
            long estimatedWait = estimateWaitSeconds(result.value(), window.admitRatePerSec());
            return new QueueStatusResponse(QueueState.WAITING, result.value(), result.queueLength(), estimatedWait, null, null);
        } catch (RedisConnectionFailureException | RedisSystemException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public QueueStatusResponse status(String userId, Long trainRunId, String classCode) {
        String normalizedClass = normalizeClass(classCode);
        try {
            Optional<AdmittedEntry> admitted = redisRepository.getAdmitted(trainRunId, normalizedClass, userId);
            if (admitted.isPresent()) {
                AdmittedEntry entry = admitted.get();
                Instant expiresAt = clock.instant().plusSeconds(entry.ttlSeconds());
                return new QueueStatusResponse(QueueState.ADMITTED, null, 0L, 0L, entry.token(), expiresAt);
            }

            OptionalLong posOpt = redisRepository.getPositionOneBased(trainRunId, normalizedClass, userId);
            long queueLength = redisRepository.getQueueLength(trainRunId, normalizedClass);
            metrics.updateQueueLength(trainRunId, normalizedClass, queueLength);
            if (posOpt.isEmpty()) {
                return new QueueStatusResponse(QueueState.NOT_IN_QUEUE, null, queueLength, null, null, null);
            }

            int admitRate = safeAdmitRate(trainRunId, normalizedClass);
            long position = posOpt.getAsLong();
            long estimatedWait = estimateWaitSeconds(position, admitRate);
            return new QueueStatusResponse(QueueState.WAITING, position, queueLength, estimatedWait, null, null);
        } catch (RedisConnectionFailureException | RedisSystemException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public void leave(String userId, Long trainRunId, String classCode) {
        String normalizedClass = normalizeClass(classCode);
        try {
            redisRepository.removeFromQueue(trainRunId, normalizedClass, userId);
        } catch (RedisConnectionFailureException | RedisSystemException ex) {
            throw unavailable(ex);
        }
    }

    /**
     * Generates HS256 admission tokens in Java first, then atomically pops & stores
     * them via admit.lua so no user can leave the queue without a token.
     */
    public int admitNextBatch(Long trainRunId, String classCode, int admitRatePerSec) {
        String normalizedClass = normalizeClass(classCode);
        if (admitRatePerSec <= 0) {
            return 0;
        }
        try {
            List<String> userIds = redisRepository.peekFront(trainRunId, normalizedClass, admitRatePerSec);
            if (userIds.isEmpty()) {
                metrics.updateQueueLength(trainRunId, normalizedClass, 0L);
                return 0;
            }
            List<Map.Entry<String, String>> userTokens = new ArrayList<>(userIds.size());
            for (String userId : userIds) {
                AdmissionTokenService.IssuedToken issued = tokenService.issue(userId, trainRunId, normalizedClass);
                userTokens.add(Map.entry(userId, issued.token()));
            }
            int admitted = redisRepository.executeAdmitBatch(
                    trainRunId, normalizedClass, tokenService.getTtlSeconds(), userTokens);
            metrics.recordQueueAdmitted(admitted);
            metrics.updateQueueLength(trainRunId, normalizedClass,
                    redisRepository.getQueueLength(trainRunId, normalizedClass));
            return admitted;
        } catch (RedisConnectionFailureException | RedisSystemException ex) {
            log.warn("Waiting room admission tick skipped due to Redis error for run={} class={}: {}",
                    trainRunId, normalizedClass, ex.getMessage());
            return 0;
        }
    }

    @Override
    public AdminQueueMetricsResponse adminMetrics(Long trainRunId, String classCode) {
        String normalizedClass = normalizeClass(classCode);
        try {
            long queueLength = redisRepository.getQueueLength(trainRunId, normalizedClass);
            long admittedCount = redisRepository.countAdmitted(trainRunId, normalizedClass);
            InventoryDtos.HoldCounts counts = inventoryService.getCounts(trainRunId, normalizedClass);
            return new AdminQueueMetricsResponse(
                    trainRunId, normalizedClass, queueLength, admittedCount,
                    counts.activeHolds(), counts.bookedSeats());
        } catch (RedisConnectionFailureException | RedisSystemException ex) {
            throw unavailable(ex);
        }
    }

    @Override
    public void clearAllKeys() {
        try {
            redisRepository.clearAllKeys();
        } catch (RuntimeException ex) {
            log.warn("Failed to clear waiting room Redis keys during reset: {}", ex.getMessage());
        }
    }

    private int safeAdmitRate(Long trainRunId, String classCode) {
        try {
            return catalogWindowService.getWindow(trainRunId, classCode).admitRatePerSec();
        } catch (ApiException ex) {
            return 1;
        }
    }

    private static long estimateWaitSeconds(long position, int admitRatePerSec) {
        int rate = Math.max(1, admitRatePerSec);
        return (long) Math.ceil((double) position / rate);
    }

    private static String normalizeClass(String classCode) {
        return classCode.trim().toUpperCase(Locale.ROOT);
    }

    private ApiException unavailable(RuntimeException ex) {
        log.error("Waiting room Redis operation failed", ex);
        return new ApiException(ErrorCode.WAITING_ROOM_UNAVAILABLE, "Waiting room service is temporarily unavailable");
    }
}
