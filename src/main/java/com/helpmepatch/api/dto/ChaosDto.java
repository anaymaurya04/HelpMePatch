package com.helpmepatch.api.dto;

public record ChaosDto(String action, String faultMode, int remainingFailures, int delayMs) {
}
