package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.DeployRepository;
import com.helpmepatch.repo.ReleaseRepository;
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
public class RollbackAction implements Action {
    private final FleetService fleet;
    private final ReleaseRepository releases;
    private final DeployRepository deploys;
    private final SimulatorService simulator;
    private final Clock clock;

    public RollbackAction(FleetService fleet, ReleaseRepository releases, DeployRepository deploys,
                          SimulatorService simulator, Clock clock) {
        this.fleet = fleet;
        this.releases = releases;
        this.deploys = deploys;
        this.simulator = simulator;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "rollback";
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
            ParamSpec.string("targetVersion", false));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            String service = Params.requireString(params, "service");
            String env = Params.requireEnum(params, "env", "prod", "staging");
            String target = Params.optionalString(params, "targetVersion");
            if (target == null) {
                return Preconditions.fail("targetVersion is required");
            }
            ServiceState state = fleet.state(ctx.sessionId(), service, env);
            Release release = releases.find(service, target).orElse(null);
            if (release == null) {
                return Preconditions.fail("Unknown release " + service + " " + target);
            }
            if (!release.healthy()) {
                return Preconditions.fail("Target release " + target + " is not healthy");
            }
            if (target.equals(state.currentVersion())) {
                return Preconditions.fail("Target version is already current");
            }
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        BigDecimal errorRate = simulator.effective(state, clock.instant()).errorRate();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("current_version", state.currentVersion());
        snapshot.put("replicas", state.replicas());
        snapshot.put("error_rate", errorRate);
        snapshot.put("updated_at", state.updatedAt());
        return snapshot;
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        String target = Params.optionalString(params, "targetVersion");
        if (target == null) {
            return ActionResult.fail("targetVersion is required");
        }
        Release release = releases.find(service, target).orElseThrow();
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        Instant now = clock.instant();
        BigDecimal start = simulator.effective(state, now).errorRate();
        fleet.updateVersion(ctx.sessionId(), service, env, target, start, now);
        deploys.insert(ctx.sessionId(), service, env, target, "ROLLBACK",
            release.healthy(), release.changelog(), key, now);
        return ActionResult.ok(Map.of("version", target));
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        String target = Params.optionalString(params, "targetVersion");
        return target != null && fleet.state(ctx.sessionId(),
                Params.requireString(params, "service"),
                Params.requireEnum(params, "env", "prod", "staging"))
            .currentVersion().equals(target);
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        String target = Params.optionalString(params, "targetVersion");
        ServiceState state = fleet.state(ctx.sessionId(),
            Params.requireString(params, "service"),
            Params.requireEnum(params, "env", "prod", "staging"));
        BigDecimal errorRate = simulator.effective(state, clock.instant()).errorRate();
        if (!state.currentVersion().equals(target)) {
            return VerifyResult.fail("current version " + state.currentVersion() + " is not " + target);
        }
        if (errorRate.compareTo(new BigDecimal("0.02")) >= 0) {
            return VerifyResult.fail("error rate " + errorRate + " is not below 0.02");
        }
        return VerifyResult.pass("version " + target + " with error rate " + errorRate);
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        String service = Params.requireString(params, "service");
        String env = Params.requireEnum(params, "env", "prod", "staging");
        String previous = String.valueOf(before.get("current_version"));
        ServiceState state = fleet.state(ctx.sessionId(), service, env);
        Instant now = clock.instant();
        BigDecimal start = simulator.effective(state, now).errorRate();
        fleet.updateVersion(ctx.sessionId(), service, env, previous, start, now);
        boolean healthy = releases.find(service, previous).map(Release::healthy).orElse(false);
        deploys.insert(ctx.sessionId(), service, env, previous, "ROLLBACK",
            healthy, "compensated rollback", key, now);
        return ActionResult.ok(Map.of("version", previous));
    }
}
