package com.tatkal.inventory.waitingroom.scheduler;

import com.tatkal.inventory.catalog.service.CatalogWindowService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Transitions SCHEDULED -> OPEN at opens_at and OPEN -> CLOSED at closes_at
 * across all Tatkal windows using ShedLock so only one instance runs per tick.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class WindowStatusScheduler {

    private final CatalogWindowService catalogWindowService;
    private final Clock clock;

    public WindowStatusScheduler(CatalogWindowService catalogWindowService, Clock clock) {
        this.catalogWindowService = catalogWindowService;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.scheduling.window-status-fixed-delay-ms:1000}")
    @SchedulerLock(name = "waitingroom_window_status", lockAtMostFor = "PT10S", lockAtLeastFor = "PT0.5S")
    public void transitionWindows() {
        catalogWindowService.transitionDueWindows(clock.instant());
    }
}
