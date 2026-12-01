package com.helpmepatch.planner;

import java.math.BigDecimal;

public record PlanGuard(String metric, String op, BigDecimal value) {
}
