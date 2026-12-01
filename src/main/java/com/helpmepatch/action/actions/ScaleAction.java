package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SimulatorService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ScaleAction implements Action, PartialApplyAction {
    private final FleetService fleet;
    private final SimulatorService simulator;
    private final Clock clock;

    public ScaleAction(FleetService fleet, SimulatorService simulator, Clock clock) {
        this.fleet = fleet;
        this.simulator = simulator;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "scale";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.MEDIUM;
    }

    @Override
    public boolean compensable() {
        return true;
    }

    @Override
    public List<ParamSpec> requiredParams() {
        return List.of(ParamSpec.string("service", true),
            ParamSpec.enumOf("env", true, "prod", "staging"),
            ParamSpec.integer("replicas", true, 1, 20));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            String service = Params.requireString(params, "service");
            String env = Params.requireEnum(params, "env", "prod", "staging");
            int replicas = Params.requireInt(params, "replicas");
            if (replicas < 1 || replicas > 20) {
                return Preconditions.fail("replicas must be between 1 and 20");
            }
            fleet.state(ctx.sessionId(), service, env);
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        ServiceState state = fleet.state(ctx.sessionId(),
            Params.requireString(params, "service"),
            Params.requireEnum(params, "env", "prod", "staging"));
        BigDecimal errorRate = simulator.effective(state, clock.instant()).errorRate();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("replicas", state.replicas());
        snapshot.put("current_version", state.currentVersion());
        snapshot.put("error_rate", errorRate);
        snapshot.put("updated_at", state.updatedAt());
        return snapshot;
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        int replicas = Params.requireInt(params, "replicas");
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        Instant now = clock.instant();
        BigDecimal start = simulator.effective(state, now).errorRate();
        fleet.updateReplicas(ctx.sessionId(), service, env, replicas, start, now);
        return ActionResult.ok(Map.of("replicas", replicas));
    }

    @Override
    public ActionResult executePartial(Ctx ctx, Map<String, Object> params, String key) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        int target = Params.requireInt(params, "replicas");
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        int midpoint = state.replicas() + (target - state.replicas()) / 2;
        Instant now = clock.instant();
        BigDecimal start = simulator.effective(state, now).errorRate();
        fleet.updateReplicas(ctx.sessionId(), service, env, midpoint, start, now);
        return ActionResult.ok(Map.of("replicas", midpoint, "partial", true));
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return fleet.state(ctx.sessionId(),
                Params.requireString(params, "service"),
                Params.requireEnum(params, "env", "prod", "staging"))
            .replicas() == Params.requireInt(params, "replicas");
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        int replicas = fleet.state(ctx.sessionId(),
                Params.requireString(params, "service"),
                Params.requireEnum(params, "env", "prod", "staging"))
            .replicas();
        int expected = Params.requireInt(params, "replicas");
        return replicas == expected
            ? VerifyResult.pass("replicas " + replicas)
            : VerifyResult.fail("replicas " + replicas + " is not " + expected);
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        int previous = ((Number) before.get("replicas")).intValue();
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        Instant now = clock.instant();
        BigDecimal start = simulator.effective(state, now).errorRate();
        fleet.updateReplicas(ctx.sessionId(), service, env, previous, start, now);
        return ActionResult.ok(Map.of("replicas", previous));
    }
}
