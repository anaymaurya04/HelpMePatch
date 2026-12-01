package com.helpmepatch.sim;

import java.math.BigDecimal;
import java.time.Instant;

public record FleetItem(
    String service, String env, String currentVersion, String lastHealthyVersion,
    int replicas, boolean deployFrozen, BigDecimal errorRate, int latencyMs, Instant updatedAt) {

    public String serviceName() {
        return service;
    }
}
