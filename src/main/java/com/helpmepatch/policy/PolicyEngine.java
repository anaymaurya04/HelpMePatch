package com.helpmepatch.policy;

import com.helpmepatch.action.Action;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.domain.VerdictType;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class PolicyEngine {
    private final PolicyConfig config;
    private final PredicateRegistry predicates;

    public PolicyEngine(PolicyLoader loader, PredicateRegistry predicates) {
        this.config = loader.load();
        this.predicates = predicates;
    }

    public PolicyDecision decide(Action action, Map<String, Object> params,
                                 ServiceState state, Role role) {
        RiskTier risk = action.riskTier(params);
        PolicyContext ctx = new PolicyContext(action, params, state, role, risk);
        for (PolicyRule rule : config.rules()) {
            if (!rule.actions().isEmpty() && !rule.actions().contains(action.name())) {
                continue;
            }
            if (rule.risk() != null && rule.risk() != risk) {
                continue;
            }
            if (!predicates.allMatch(rule.when(), ctx)) {
                continue;
            }
            if (rule.effects() != null) {
                String raw = rule.effects().get(role.name());
                if (raw == null) {
                    continue;
                }
                return decision(raw, rule);
            }
            return decision(rule.effect(), rule);
        }
        return new PolicyDecision(VerdictType.DENY, null, "no-match",
            "No policy permits this action for your role.",
            "Switch to a role that can perform this action or ask an admin.");
    }

    private PolicyDecision decision(String raw, PolicyRule rule) {
        if (raw.startsWith("NEEDS_APPROVAL(")) {
            Role required = Role.valueOf(raw.substring(
                "NEEDS_APPROVAL(".length(), raw.length() - 1));
            return new PolicyDecision(VerdictType.NEEDS_APPROVAL, required, rule.id(),
                null, null);
        }
        VerdictType type = VerdictType.valueOf(raw);
        return new PolicyDecision(type, null, rule.id(),
            type == VerdictType.DENY
                ? (rule.denyReason() == null ? "Denied by policy " + rule.id() : rule.denyReason())
                : null,
            type == VerdictType.DENY ? rule.suggestedAlternative() : null);
    }
}
