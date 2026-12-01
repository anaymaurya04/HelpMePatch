package com.helpmepatch.domain;

import java.time.Instant;

public record AuditEntry(
    long seq, String sessionId, int sessionSeq, String runId, String stepId,
    String actor, String role, String via, String eventType, String payloadText,
    String prevHash, String entryHash, Instant createdAt) {
}
