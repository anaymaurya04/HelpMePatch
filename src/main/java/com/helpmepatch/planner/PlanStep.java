package com.helpmepatch.planner;

import java.util.Map;

public record PlanStep(String action, Map<String, Object> params, PlanGuard guard) {
    public PlanStep(String action, Map<String, Object> params) {
        this(action, params, null);
    }
}
