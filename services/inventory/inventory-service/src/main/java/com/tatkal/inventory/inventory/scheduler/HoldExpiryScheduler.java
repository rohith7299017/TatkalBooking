package com.tatkal.inventory.inventory.scheduler;

import com.tatkal.inventory.inventory.service.InventoryService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically expires stale HELD bookings using ShedLock so multiple instances
 * never sweep the same batch concurrently.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class HoldExpiryScheduler {

    public static final int DEFAULT_BATCH_SIZE = 200;

    private final InventoryService inventoryService;

    public HoldExpiryScheduler(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @Scheduled(fixedDelayString = "${app.scheduling.expiry-fixed-delay-ms:5000}")
    @SchedulerLock(name = "inventory_hold_expiry_sweeper", lockAtMostFor = "PT25S", lockAtLeastFor = "PT1S")
    public void sweepExpiredHolds() {
        inventoryService.expireStaleHolds(DEFAULT_BATCH_SIZE);
    }
}
