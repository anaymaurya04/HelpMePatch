package com.helpmepatch.policy;

import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.Role;

import java.util.Map;

public record VerdictCase(
    String scenario,
    String action,
    Map<String, Object> params,
    String service,
    String env,
    boolean frozen,
    RiskTier risk,
    String engineer,
    String lead,
    String admin
) {
    public String expected(Role role) {
        return switch (role) {
            case engineer -> engineer;
            case release_lead -> lead;
            case admin -> admin;
        };
    }
}
