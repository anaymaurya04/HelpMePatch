package com.helpmepatch.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record FleetItemDto(
    String service, String env, String currentVersion, String lastHealthyVersion,
    int replicas, boolean deployFrozen, BigDecimal errorRate, int latencyMs,
    Instant updatedAt) {
}
