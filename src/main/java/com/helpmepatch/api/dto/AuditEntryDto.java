package com.helpmepatch.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

public record AuditEntryDto(int sessionSeq, String runId, String stepId, String actor,
                            String role, String via, String eventType, JsonNode payload,
                            String prevHash, String entryHash, Instant createdAt) {
}
