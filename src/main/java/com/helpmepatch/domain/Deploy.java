package com.helpmepatch.domain;

import java.time.Instant;

public record Deploy(
    long id, String sessionId, String serviceName, String env, String version,
    String kind, boolean healthy, String changelog, Instant deployedAt, String stepKey) {
}
