package com.helpmepatch.api.dto;

import java.util.Map;

public record StepDto(
    String id, int stepIndex, String action, Map<String, Object> params,
    Map<String, Object> guard, String verdict, String status,
    Map<String, Object> before, Map<String, Object> after, Map<String, Object> result,
    String errorMessage, int attempts) {
}
