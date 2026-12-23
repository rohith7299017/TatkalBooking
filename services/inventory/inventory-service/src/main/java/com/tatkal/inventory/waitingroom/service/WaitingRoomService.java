package com.tatkal.inventory.waitingroom.service;

import java.time.Instant;

public interface WaitingRoomService {

    enum QueueState {
        NOT_IN_QUEUE,
        WAITING,
        ADMITTED
    }

    record JoinRequest(Long trainRunId, String classCode) {
    }

    record QueueStatusResponse(
            QueueState state,
            Long position,
            long queueLength,
            Long estimatedWaitSeconds,
            String admissionToken,
            Instant admissionExpiresAt) {
    }

    record AdminQueueMetricsResponse(
            Long trainRunId,
            String classCode,
            long queueLength,
            long admittedCount,
            long activeHolds,
            long bookedSeats) {
    }

    QueueStatusResponse join(String userId, Long trainRunId, String classCode);

    QueueStatusResponse status(String userId, Long trainRunId, String classCode);

    void leave(String userId, Long trainRunId, String classCode);

    AdminQueueMetricsResponse adminMetrics(Long trainRunId, String classCode);

    void clearAllKeys();
}
