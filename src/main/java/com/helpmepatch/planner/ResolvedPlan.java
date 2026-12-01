package com.helpmepatch.planner;

import java.util.List;

public record ResolvedPlan(Plan plan, List<String> errors) {
}
