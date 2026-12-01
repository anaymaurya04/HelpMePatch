package com.helpmepatch.policy;

import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.VerdictType;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Component
public class PlanVerdictAggregator {
    public PlanVerdict aggregate(List<PolicyDecision> decisions) {
        if (decisions.stream().anyMatch(d -> d.type() == VerdictType.DENY)) {
            return new PlanVerdict(VerdictType.DENY, null, decisions);
        }
        var approvals = decisions.stream()
            .filter(d -> d.type() == VerdictType.NEEDS_APPROVAL)
            .map(PolicyDecision::requiredRole)
            .filter(Objects::nonNull)
            .toList();
        if (!approvals.isEmpty()) {
            Role highest = approvals.stream()
                .max(Comparator.comparingInt(r -> r.rank))
                .orElseThrow();
            return new PlanVerdict(VerdictType.NEEDS_APPROVAL, highest, decisions);
        }
        return new PlanVerdict(VerdictType.ALLOW, null, decisions);
    }
}
