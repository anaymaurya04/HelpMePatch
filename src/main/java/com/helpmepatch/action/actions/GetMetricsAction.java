package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.sim.EffectiveMetrics;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SimulatorService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetMetricsAction implements Action {
    private final FleetService fleet;
    private final SimulatorService simulator;
    private final Clock clock;

    public GetMetricsAction(FleetService fleet, SimulatorService simulator, Clock clock) {
        this.fleet = fleet;
        this.simulator = simulator;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "get_metrics";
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
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        EffectiveMetrics metrics = simulator.effective(state, clock.instant());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", service);
        data.put("env", env);
        data.put("error_rate", metrics.errorRate());
        data.put("latency_ms", metrics.latencyMs());
        data.put("target_error_rate", metrics.targetErrorRate());
        data.put("updated_at", state.updatedAt());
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
