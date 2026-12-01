package com.helpmepatch.sim;

import java.math.BigDecimal;

public record EffectiveMetrics(BigDecimal errorRate, int latencyMs, BigDecimal targetErrorRate) {
}
