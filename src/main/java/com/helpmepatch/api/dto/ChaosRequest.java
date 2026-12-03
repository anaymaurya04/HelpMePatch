package com.helpmepatch.api.dto;

public record ChaosRequest(String action, String faultMode,
                           Integer remainingFailures, Integer delayMs) {
}
