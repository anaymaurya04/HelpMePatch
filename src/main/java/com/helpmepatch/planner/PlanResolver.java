package com.helpmepatch.planner;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.ParamSpec;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class PlanResolver {
    private static final Set<String> ENV_SCOPED_ACTIONS = Set.of(
        "get_status", "get_metrics", "list_deploys", "correlate_changes",
        "deploy", "rollback", "scale");
    private static final Set<String> READ_ACTIONS = Set.of(
        "get_status", "get_metrics", "list_deploys", "correlate_changes");

    private final FleetService fleet;
    private final ActionRegistry registry;

    public PlanResolver(FleetService fleet, ActionRegistry registry) {
        this.fleet = fleet;
        this.registry = registry;
    }

    public ResolvedPlan resolve(Plan plan, String sessionId,
                                IntentNormalizer.NormalizedIntent intent) {
        List<String> errors = new ArrayList<>();
        List<PlanStep> steps = new ArrayList<>();
        for (PlanStep step : plan.steps()) {
            Map<String, Object> params = step.params() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(step.params());
            Set<String> allowed = allowedParams(step.action());
            // Models regularly attach a param from a neighbouring action (for example
            // targetVersion on scale). Drop anything the action does not accept instead of
            // failing the whole plan and falling back.
            if (!allowed.isEmpty()) {
                params.keySet().retainAll(allowed);
            }
            if (ENV_SCOPED_ACTIONS.contains(step.action())) {
                String defaultEnv = READ_ACTIONS.contains(step.action())
                    && intent.sourceEnv() != null ? intent.sourceEnv() : intent.env();
                putIfAllowed(params, allowed, "env", defaultEnv);
            }
            putIfAllowed(params, allowed, "service", intent.service());
            if ("deploy".equals(step.action()) || "rollback".equals(step.action())) {
                putIfAllowed(params, allowed, "targetVersion", intent.targetVersion());
            }
            if ("rollback".equals(step.action()) && params.get("targetVersion") == null) {
                Object service = params.get("service");
                Object env = params.get("env");
                if (service == null) {
                    errors.add("Rollback requires a service");
                } else {
                    Optional<String> target = fleet.lastHealthyVersion(
                        sessionId, service.toString(), String.valueOf(env));
                    if (target.isPresent()) {
                        params.put("targetVersion", target.get());
                    } else {
                        errors.add("No healthy rollback target for " + service + "/" + env);
                    }
                }
            }
            if ("scale".equals(step.action())) {
                putIfAllowed(params, allowed, "replicas", intent.replicas());
            }
            if ("post_status_update".equals(step.action())) {
                putIfAllowed(params, allowed, "severity", intent.severity());
                putIfAllowed(params, allowed, "message", intent.message());
            }
            if ("page_oncall".equals(step.action())) {
                putIfAllowed(params, allowed, "message", intent.message());
            }
            steps.add(new PlanStep(step.action(), params, step.guard()));
        }
        // A model may return steps and still set the clarification flag. If the steps are
        // present, the missing detail was resolvable, so treat it as a real plan.
        boolean clarification = plan.clarificationNeeded() && steps.isEmpty();
        return new ResolvedPlan(
            new Plan(plan.explanation(), steps, clarification,
                clarification ? plan.clarificationQuestion() : null),
            errors);
    }

    private Set<String> allowedParams(String actionName) {
        return registry.get(actionName)
            .map(Action::requiredParams)
            .map(specs -> specs.stream().map(ParamSpec::name).collect(Collectors.toSet()))
            .orElse(Set.of());
    }

    private static void putIfAllowed(Map<String, Object> params, Set<String> allowed,
                                     String key, Object value) {
        if (value == null) {
            return;
        }
        if (!allowed.isEmpty() && !allowed.contains(key)) {
            return;
        }
        params.putIfAbsent(key, value);
    }
}
