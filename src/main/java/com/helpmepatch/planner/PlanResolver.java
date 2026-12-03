package com.helpmepatch.planner;

import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class PlanResolver {
    private static final Set<String> ENV_SCOPED_ACTIONS = Set.of(
        "get_status", "get_metrics", "list_deploys", "correlate_changes",
        "deploy", "rollback", "scale");
    private static final Set<String> READ_ACTIONS = Set.of(
        "get_status", "get_metrics", "list_deploys", "correlate_changes");

    private final FleetService fleet;

    public PlanResolver(FleetService fleet) {
        this.fleet = fleet;
    }

    public ResolvedPlan resolve(Plan plan, String sessionId,
                                IntentNormalizer.NormalizedIntent intent) {
        List<String> errors = new ArrayList<>();
        List<PlanStep> steps = new ArrayList<>();
        for (PlanStep step : plan.steps()) {
            Map<String, Object> params = step.params() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(step.params());
            if (ENV_SCOPED_ACTIONS.contains(step.action())) {
                String defaultEnv = READ_ACTIONS.contains(step.action())
                    && intent.sourceEnv() != null ? intent.sourceEnv() : intent.env();
                params.putIfAbsent("env", defaultEnv);
            }
            if ("rollback".equals(step.action()) && params.get("targetVersion") == null) {
                Object service = params.get("service");
                Object env = params.get("env");
                if (service == null) {
                    errors.add("Rollback requires a service");
                } else {
                    Optional<String> target = fleet.lastHealthyVersion(
                        sessionId, service.toString(), env.toString());
                    if (target.isPresent()) {
                        params.put("targetVersion", target.get());
                    } else {
                        errors.add("No healthy rollback target for " + service + "/" + env);
                    }
                }
            }
            steps.add(new PlanStep(step.action(), params, step.guard()));
        }
        return new ResolvedPlan(
            new Plan(plan.explanation(), steps, plan.clarificationNeeded(),
                plan.clarificationQuestion()),
            errors);
    }
}
