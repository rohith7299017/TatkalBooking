package com.tatkal.inventory.waitingroom.scheduler;

import com.tatkal.inventory.catalog.service.CatalogWindowService;
import com.tatkal.inventory.waitingroom.service.RedisWaitingRoomService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Periodically admits up to admit_rate_per_sec users from every OPEN window's
 * Redis queue using atomic admit.lua, guarded by ShedLock.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class AdmissionTickScheduler {

    private final CatalogWindowService catalogWindowService;
    private final RedisWaitingRoomService waitingRoomService;

    public AdmissionTickScheduler(CatalogWindowService catalogWindowService,
                                  RedisWaitingRoomService waitingRoomService) {
        this.catalogWindowService = catalogWindowService;
        this.waitingRoomService = waitingRoomService;
    }

    @Scheduled(fixedDelayString = "${app.scheduling.admit-fixed-delay-ms:1000}")
    @SchedulerLock(name = "waitingroom_admission_tick", lockAtMostFor = "PT10S", lockAtLeastFor = "PT0.5S")
    public void admitTick() {
        List<CatalogWindowService.WindowInfo> openWindows = catalogWindowService.getOpenWindows();
        for (CatalogWindowService.WindowInfo window : openWindows) {
            waitingRoomService.admitNextBatch(
                    window.trainRunId(),
                    window.classCode(),
                    window.admitRatePerSec());
        }
    }
}
