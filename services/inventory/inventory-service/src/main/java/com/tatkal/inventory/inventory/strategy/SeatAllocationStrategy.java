package com.tatkal.inventory.inventory.strategy;

import com.tatkal.inventory.inventory.service.InventoryDtos;

import java.util.List;

/**
 * Locking strategy used when selecting and reserving seat-leg rows inside a
 * READ_COMMITTED transaction.
 */
public interface SeatAllocationStrategy {

    String name();

    /**
     * Attempts to hold {@code seatCount} seats for legs [{@code fromStopSeq}, {@code toStopSeq - 1}].
     * Caller runs inside a READ_COMMITTED transaction.
     *
     * @return the locked and updated seats (size == seatCount), or empty if insufficient seats exist.
     */
    List<InventoryDtos.AllocatedSeat> allocateSeats(
            Long bookingId,
            Long trainRunId,
            String classCode,
            int fromStopSeq,
            int toStopSeq,
            int seatCount,
            int holdSeconds);
}
