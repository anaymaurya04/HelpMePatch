package com.helpmepatch.engine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DryRunStep(
    int stepIndex, String action, Map<String, Object> before, Map<String, Object> after,
    List<Change> changes, BigDecimal predictedErrorRate, Boolean guardResult, String error) {
}
