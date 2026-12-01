package com.helpmepatch.domain;

import java.math.BigDecimal;
import java.time.Instant;

public record ServiceState(
    String sessionId, String serviceName, String env,
    String currentVersion, int replicas, boolean deployFrozen,
    BigDecimal errorRate, Instant updatedAt) {
}
