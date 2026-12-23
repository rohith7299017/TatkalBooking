package com.tatkal.inventory.inventory.service;

import java.util.List;
import java.util.Set;

/**
 * Public boundary of the inventory module. Other packages interact with seat
 * inventory only through this interface.
 */
public interface InventoryService {

    int generateInventory(Long trainRunId, List<InventoryDtos.SeatGenerationSpec> seats, int maxStopSeq);

    int countAvailableSeats(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq);

    Set<Long> findAvailableSeatIds(Long trainRunId, String classCode, int fromStopSeq, int toStopSeq);

    InventoryDtos.HoldResponse holdSeats(InventoryDtos.HoldRequest request);

    InventoryDtos.HoldResponse confirmHold(Long bookingId);

    void releaseHold(Long bookingId);

    InventoryDtos.HoldResponse getHold(Long bookingId);

    InventoryDtos.HoldCounts getCounts(Long trainRunId, String classCode);

    int expireStaleHolds(int batchSize);

    void resetAllInventory();
}
