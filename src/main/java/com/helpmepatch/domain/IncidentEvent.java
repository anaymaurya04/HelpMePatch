package com.helpmepatch.domain;

import java.time.Instant;

public record IncidentEvent(
    long id, String sessionId, String kind, String serviceName,
    String severity, String message, String stepKey, Instant createdAt) {
}
