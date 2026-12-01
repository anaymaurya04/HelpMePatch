package com.helpmepatch.policy;

import com.helpmepatch.domain.RiskTier;

import java.util.List;
import java.util.Map;

public record PolicyRule(
    String id,
    List<String> actions,
    RiskTier risk,
    List<String> when,
    String effect,
    Map<String, String> effects,
    String denyReason,
    String suggestedAlternative
) {
}
