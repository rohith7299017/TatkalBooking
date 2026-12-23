package com.tatkal.inventory.waitingroom.service;

import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.metrics.InventoryMetrics;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Streams waiting-room status over Server-Sent Events using virtual threads
 * (scales to thousands of concurrent idle streams with minimal memory).
 * Emits status every 2 seconds, a heartbeat comment every 15 seconds, and
 * closes automatically once the user is ADMITTED or leaves the queue.
 */
@Service
public class QueueSseService {

    private final WaitingRoomService waitingRoomService;
    private final InventoryMetrics metrics;
    private final AppProperties properties;

    public QueueSseService(WaitingRoomService waitingRoomService,
                           InventoryMetrics metrics,
                           AppProperties properties) {
        this.waitingRoomService = waitingRoomService;
        this.metrics = metrics;
        this.properties = properties;
    }

    public SseEmitter openStream(String userId, Long trainRunId, String classCode) {
        long timeoutMs = properties.waitingRoom() != null && properties.waitingRoom().sseTimeoutMs() > 0
                ? properties.waitingRoom().sseTimeoutMs()
                : 600_000L;
        long pollMs = properties.waitingRoom() != null && properties.waitingRoom().ssePollIntervalMs() > 0
                ? properties.waitingRoom().ssePollIntervalMs()
                : 2_000L;
        long heartbeatMs = properties.waitingRoom() != null && properties.waitingRoom().sseHeartbeatIntervalMs() > 0
                ? properties.waitingRoom().sseHeartbeatIntervalMs()
                : 15_000L;

        SseEmitter emitter = new SseEmitter(timeoutMs);
        AtomicBoolean active = new AtomicBoolean(true);
        metrics.sseConnected();

        Runnable cleanup = () -> {
            if (active.compareAndSet(true, false)) {
                metrics.sseDisconnected();
            }
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(ex -> cleanup.run());

        Thread.ofVirtual().name("queue-sse-" + trainRunId + "-" + userId).start(() -> {
            long lastHeartbeatNanos = System.nanoTime();
            try {
                while (active.get()) {
                    WaitingRoomService.QueueStatusResponse status =
                            waitingRoomService.status(userId, trainRunId, classCode);
                    emitter.send(SseEmitter.event()
                            .name("status")
                            .data(status, MediaType.APPLICATION_JSON));

                    if (status.state() == WaitingRoomService.QueueState.ADMITTED
                            || status.state() == WaitingRoomService.QueueState.NOT_IN_QUEUE) {
                        emitter.complete();
                        break;
                    }

                    long nowNanos = System.nanoTime();
                    if ((nowNanos - lastHeartbeatNanos) >= heartbeatMs * 1_000_000L) {
                        emitter.send(SseEmitter.event().comment("heartbeat"));
                        lastHeartbeatNanos = nowNanos;
                    }

                    Thread.sleep(pollMs);
                }
            } catch (IOException | IllegalStateException ex) {
                // Client disconnected or emitter already completed.
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException ex) {
                emitter.completeWithError(ex);
            } finally {
                cleanup.run();
            }
        });

        return emitter;
    }
}
