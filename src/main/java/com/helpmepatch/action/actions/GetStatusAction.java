package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.sim.FleetItem;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetStatusAction implements Action {
    private final FleetService fleet;

    public GetStatusAction(FleetService fleet) {
        this.fleet = fleet;
    }

    @Override
    public String name() {
        return "get_status";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.READ;
    }

    @Override
    public boolean compensable() {
        return false;
    }

    @Override
    public List<ParamSpec> requiredParams() {
        return List.of(ParamSpec.string("service", true),
            ParamSpec.enumOf("env", true, "prod", "staging"));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            fleet.get(ctx.sessionId(),
                Params.requireString(params, "service"),
                Params.requireEnum(params, "env", "prod", "staging"));
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        return Map.of();
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        FleetItem item = fleet.get(ctx.sessionId(),
            Params.requireString(params, "service"),
            Params.requireEnum(params, "env", "prod", "staging"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", item.service());
        data.put("env", item.env());
        data.put("current_version", item.currentVersion());
        data.put("last_healthy_version", item.lastHealthyVersion());
        data.put("replicas", item.replicas());
        data.put("deploy_frozen", item.deployFrozen());
        data.put("error_rate", item.errorRate());
        data.put("latency_ms", item.latencyMs());
        data.put("updated_at", item.updatedAt());
        return ActionResult.ok(data);
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return false;
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        return VerifyResult.pass("read-only action");
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        return ActionResult.ok(Map.of());
    }
}
