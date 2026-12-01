package com.helpmepatch.policy;

import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.VerdictType;

import java.util.List;

public record PlanVerdict(
    VerdictType overall,
    Role requiredRole,
    List<PolicyDecision> steps
) {
}
