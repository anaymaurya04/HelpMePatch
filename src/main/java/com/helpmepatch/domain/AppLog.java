package com.helpmepatch.domain;

import java.time.Instant;

public record AppLog(
    long id, String sessionId, String serviceName, String level, String message, Instant loggedAt) {
}
