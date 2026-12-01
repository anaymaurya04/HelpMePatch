package com.helpmepatch.planner;

import java.util.List;

public record Plan(
    String explanation,
    List<PlanStep> steps,
    boolean clarificationNeeded,
    String clarificationQuestion
) {
}
