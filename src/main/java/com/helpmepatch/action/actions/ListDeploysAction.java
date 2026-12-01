package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.Deploy;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.repo.DeployRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ListDeploysAction implements Action {
    private final FleetService fleet;
    private final DeployRepository deploys;

    public ListDeploysAction(FleetService fleet, DeployRepository deploys) {
        this.fleet = fleet;
        this.deploys = deploys;
    }

    @Override
    public String name() {
        return "list_deploys";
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
            fleet.state(ctx.sessionId(),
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
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        List<Map<String, Object>> items = deploys.findRecent(ctx.sessionId(), service, env, 10)
            .stream().map(ListDeploysAction::toMap).toList();
        return ActionResult.ok(Map.of("deploys", items));
    }

    private static Map<String, Object> toMap(Deploy deploy) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("version", deploy.version());
        item.put("kind", deploy.kind());
        item.put("healthy", deploy.healthy());
        item.put("changelog", deploy.changelog());
        item.put("deployed_at", deploy.deployedAt());
        return item;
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
