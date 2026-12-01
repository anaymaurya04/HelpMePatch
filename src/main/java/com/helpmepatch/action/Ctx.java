package com.helpmepatch.action;

public record Ctx(
    String sessionId,
    String runId,
    String stepId,
    int stepIndex,
    boolean dryRun
) {
}
