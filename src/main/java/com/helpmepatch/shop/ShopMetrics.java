package com.helpmepatch.shop;

import java.math.BigDecimal;
import java.time.Instant;

public record ShopMetrics(
    String mode,
    boolean running,
    String releaseSha,
    String lastHealthySha,
    long shopperRequests,
    long shopperFailures,
    BigDecimal shopperErrorRate,
    long latestProbeRequests,
    long latestProbeFailures,
    BigDecimal latestProbeErrorRate,
    String latestProbeSource,
    Instant latestProbeAt
) {
}
