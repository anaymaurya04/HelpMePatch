package com.helpmepatch.domain;

import java.util.Map;

public record RunStep(
    String id, String sessionId, String runId, int stepIndex,
    String action, Map<String, Object> params, Map<String, Object> guard,
    String verdict, StepStatus status, String idempotencyKey,
    Map<String, Object> before, Map<String, Object> after, Map<String, Object> result,
    String errorMessage, int attempts) {
}
