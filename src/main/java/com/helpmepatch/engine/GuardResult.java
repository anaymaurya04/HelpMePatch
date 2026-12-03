package com.helpmepatch.engine;

import java.math.BigDecimal;

public record GuardResult(boolean passed, String metric, String op,
                          BigDecimal value, BigDecimal observed) {
}
