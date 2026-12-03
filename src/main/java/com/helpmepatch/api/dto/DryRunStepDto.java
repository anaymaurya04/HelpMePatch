package com.helpmepatch.api.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DryRunStepDto(
    int stepIndex, String action, Map<String, Object> before, Map<String, Object> after,
    List<ChangeDto> changes, BigDecimal predictedErrorRate, Boolean guardResult, String error) {
}
