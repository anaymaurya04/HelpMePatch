package com.helpmepatch.policy;

import com.helpmepatch.action.Action;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.ServiceState;

import java.util.Map;

public record PolicyContext(
    Action action,
    Map<String, Object> params,
    ServiceState state,
    Role role,
    RiskTier risk
) {
}
