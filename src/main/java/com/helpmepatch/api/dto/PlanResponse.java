package com.helpmepatch.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record PlanResponse(
    String runId, String status, String source, String explanation,
    JsonNode plan, JsonNode verdicts, String overallVerdict, String requiredRole,
    List<DryRunStepDto> dryRun, boolean clarificationNeeded, String clarificationQuestion,
    String requestedBy) {
}
