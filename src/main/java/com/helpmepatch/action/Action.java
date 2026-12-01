package com.helpmepatch.action;

import com.helpmepatch.domain.RiskTier;

import java.util.List;
import java.util.Map;

public interface Action {
    String name();

    RiskTier riskTier(Map<String, Object> params);

    boolean compensable();

    List<ParamSpec> requiredParams();

    Preconditions check(Ctx ctx, Map<String, Object> params);

    Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params);

    ActionResult execute(Ctx ctx, Map<String, Object> params, String key);

    boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before);

    VerifyResult verify(Ctx ctx, Map<String, Object> params);

    ActionResult compensate(Ctx ctx, Map<String, Object> params,
                           Map<String, Object> before, String key);
}
