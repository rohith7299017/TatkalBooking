package com.tatkal.inventory.common.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryMetricsTest {

    @Test
    void registersAndUpdatesAllInventoryAndWaitingRoomMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        InventoryMetrics metrics = new InventoryMetrics(registry);

        metrics.recordHoldOutcome("held", "SKIP_LOCKED", Duration.ofMillis(12));
        metrics.recordConfirmOutcome("confirmed");
        metrics.recordRelease();
        metrics.recordExpiredHolds(3);
        metrics.recordQueueJoin("queued");
        metrics.recordQueueAdmitted(2);
        metrics.updateQueueLength(10L, "3A", 42L);
        metrics.sseConnected();
        metrics.sseConnected();
        metrics.sseDisconnected();

        assertThat(registry.get("inventory.holds.total").tag("outcome", "held").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("inventory.holds.duration").tag("strategy", "SKIP_LOCKED").timer().count()).isEqualTo(1L);
        assertThat(registry.get("inventory.holds.confirmed").tag("outcome", "confirmed").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("inventory.holds.released").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("inventory.holds.expired").counter().count()).isEqualTo(3.0);
        assertThat(registry.get("waitingroom.joins").tag("outcome", "queued").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("waitingroom.admitted").counter().count()).isEqualTo(2.0);
        assertThat(registry.get("waitingroom.queue.length").tag("trainRunId", "10").gauge().value()).isEqualTo(42.0);
        assertThat(registry.get("waitingroom.sse.connections").gauge().value()).isEqualTo(1.0);
    }
}
