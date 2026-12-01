package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.AppLog;
import com.helpmepatch.domain.Deploy;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.repo.DeployRepository;
import com.helpmepatch.repo.LogRepository;
import com.helpmepatch.sim.FleetItem;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class CorrelateChangesAction implements Action {
    private final FleetService fleet;
    private final DeployRepository deploys;
    private final LogRepository logs;
    private final Clock clock;

    public CorrelateChangesAction(FleetService fleet, DeployRepository deploys,
                                  LogRepository logs, Clock clock) {
        this.fleet = fleet;
        this.deploys = deploys;
        this.logs = logs;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "correlate_changes";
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
        FleetItem item = fleet.get(ctx.sessionId(), service, env);
        Optional<Deploy> latest = deploys.findLatest(ctx.sessionId(), service, env);

        Instant since = latest.map(Deploy::deployedAt)
            .filter(t -> t.isAfter(clock.instant().minus(24, ChronoUnit.HOURS)))
            .orElseGet(() -> clock.instant().minus(24, ChronoUnit.HOURS));
        List<AppLog> recent = new ArrayList<>(logs.findSince(ctx.sessionId(), service, since, 50));
        recent.sort(Comparator
            .comparing((AppLog log) -> !"ERROR".equals(log.level()) && !"WARN".equals(log.level()))
            .thenComparing(AppLog::loggedAt, Comparator.reverseOrder()));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", service);
        data.put("env", env);
        data.put("current_version", item.currentVersion());
        data.put("error_rate", item.errorRate());
        data.put("latency_ms", item.latencyMs());
        data.put("last_deploy", latest.map(CorrelateChangesAction::deployMap).orElse(null));
        data.put("log_samples", recent.stream().limit(5).map(CorrelateChangesAction::logMap).toList());
        data.put("correlation", correlation(item, latest));
        return ActionResult.ok(data);
    }

    private static String correlation(FleetItem item, Optional<Deploy> latest) {
        if (latest.isEmpty()) {
            return "No deploys recorded for " + item.service() + "/" + item.env() + ".";
        }
        Deploy deploy = latest.get();
        if (deploy.healthy() && item.errorRate().compareTo(new BigDecimal("0.02")) < 0) {
            return "No error onset correlated with the latest deploy.";
        }
        return "Errors began after " + deploy.version() + " ("
            + (deploy.healthy() ? "healthy" : "unhealthy") + "). Last healthy version: "
            + (item.lastHealthyVersion() == null ? "none" : item.lastHealthyVersion()) + ".";
    }

    private static Map<String, Object> deployMap(Deploy deploy) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", deploy.version());
        map.put("kind", deploy.kind());
        map.put("healthy", deploy.healthy());
        map.put("changelog", deploy.changelog());
        map.put("deployed_at", deploy.deployedAt());
        return map;
    }

    private static Map<String, Object> logMap(AppLog log) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("level", log.level());
        map.put("message", log.message());
        map.put("logged_at", log.loggedAt());
        return map;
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
