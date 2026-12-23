package com.tatkal.inventory.common.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Central Prometheus metrics for inventory and waiting room (Section 13 M9).
 */
@Component
public class InventoryMetrics {

    private final MeterRegistry registry;
    private final AtomicInteger activeSseConnections = new AtomicInteger(0);
    private final Map<String, AtomicLong> queueLengths = new ConcurrentHashMap<>();

    public InventoryMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("waitingroom.sse.connections", activeSseConnections, AtomicInteger::get)
                .description("Currently open SSE queue stream connections")
                .register(registry);
    }

    public void recordHoldOutcome(String outcome, String strategy, Duration duration) {
        Counter.builder("inventory.holds.total")
                .description("Seat hold requests by outcome")
                .tag("outcome", outcome)
                .tag("strategy", strategy)
                .register(registry)
                .increment();
        Timer.builder("inventory.holds.duration")
                .description("Duration of seat hold allocation")
                .tag("strategy", strategy)
                .tag("outcome", outcome)
                .register(registry)
                .record(duration);
    }

    public void recordConfirmOutcome(String outcome) {
        Counter.builder("inventory.holds.confirmed")
                .description("Seat hold confirmation requests by outcome")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }

    public void recordRelease() {
        Counter.builder("inventory.holds.released")
                .description("Seat hold release operations")
                .register(registry)
                .increment();
    }

    public void recordExpiredHolds(int count) {
        if (count > 0) {
            Counter.builder("inventory.holds.expired")
                    .description("Seat holds expired by the sweeper")
                    .register(registry)
                    .increment(count);
        }
    }

    public void recordQueueJoin(String outcome) {
        Counter.builder("waitingroom.joins")
                .description("Waiting room join attempts by outcome")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }

    public void recordQueueAdmitted(int count) {
        if (count > 0) {
            Counter.builder("waitingroom.admitted")
                    .description("Users admitted from the waiting room")
                    .register(registry)
                    .increment(count);
        }
    }

    public void updateQueueLength(Long trainRunId, String classCode, long length) {
        String key = trainRunId + ":" + classCode;
        AtomicLong gauge = queueLengths.computeIfAbsent(key, k -> {
            AtomicLong holder = new AtomicLong(length);
            Gauge.builder("waitingroom.queue.length", holder, AtomicLong::get)
                    .description("Current waiting room queue length")
                    .tag("trainRunId", String.valueOf(trainRunId))
                    .tag("classCode", classCode)
                    .register(registry);
            return holder;
        });
        gauge.set(length);
    }

    public void sseConnected() {
        activeSseConnections.incrementAndGet();
    }

    public void sseDisconnected() {
        activeSseConnections.updateAndGet(v -> Math.max(0, v - 1));
    }

    public int getActiveSseConnections() {
        return activeSseConnections.get();
    }
}
