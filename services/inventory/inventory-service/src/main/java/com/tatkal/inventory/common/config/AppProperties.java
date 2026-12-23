package com.tatkal.inventory.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String internalApiKey,
        String admissionTokenSecret,
        long admissionTtlSeconds,
        String admissionIssuer,
        int holdSeconds,
        int maxHoldSeconds,
        String allocationStrategy,
        Scheduling scheduling,
        WaitingRoom waitingRoom) {

    public record Scheduling(
            boolean enabled,
            long expiryFixedDelayMs,
            long admitFixedDelayMs,
            long windowStatusFixedDelayMs) {
    }

    public record WaitingRoom(
            long ssePollIntervalMs,
            long sseHeartbeatIntervalMs,
            long sseTimeoutMs) {
    }
}
