package com.helpmepatch.planner;

public record PlanProposal(
    String source,
    Plan plan,
    String explanation,
    boolean clarificationNeeded,
    String clarificationQuestion
) {
}
