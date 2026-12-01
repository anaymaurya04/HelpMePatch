package com.helpmepatch.domain;

public record ChaosConfig(
    String sessionId, String actionName, FaultMode faultMode,
    int remainingFailures, int delayMs) {
}
