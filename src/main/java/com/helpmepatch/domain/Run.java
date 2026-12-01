package com.helpmepatch.domain;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

public record Run(
    String id, String sessionId, String goal, String actor, String role,
    Via via, Source source, RunStatus status, String outcome,
    String approvedBy, String approverRole, JsonNode plan, JsonNode verdicts,
    Instant createdAt, Instant updatedAt) {
}
