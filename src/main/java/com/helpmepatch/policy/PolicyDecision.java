package com.helpmepatch.policy;

import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.VerdictType;

public record PolicyDecision(
    VerdictType type,
    Role requiredRole,
    String ruleId,
    String denyReason,
    String suggestedAlternative
) {
    public String display() {
        return type == VerdictType.NEEDS_APPROVAL
            ? "NEEDS_APPROVAL(" + requiredRole.name() + ")"
            : type.name();
    }
}
