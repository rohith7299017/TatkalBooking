package com.tatkal.inventory.catalog.service;

import com.tatkal.inventory.catalog.entity.WindowStatus;

import java.time.Instant;
import java.util.List;

/**
 * Service interface exposed by catalog to waitingroom so waitingroom never
 * queries tatkal_windows directly.
 */
public interface CatalogWindowService {

    record WindowInfo(Long id, Long trainRunId, String classCode, WindowStatus status,
                      Instant opensAt, Instant closesAt, int admitRatePerSec) {
    }

    WindowInfo getWindow(Long trainRunId, String classCode);

    List<WindowInfo> getOpenWindows();

    int transitionDueWindows(Instant now);
}
