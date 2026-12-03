package com.helpmepatch.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;

public record RunDetailDto(
    String id, String goal, String actor, String role, String via, String source,
    String status, String outcome, String approvedBy, String approverRole,
    JsonNode plan, JsonNode verdicts, List<StepDto> steps,
    Instant createdAt, Instant updatedAt) {
}
