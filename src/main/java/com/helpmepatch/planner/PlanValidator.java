package com.helpmepatch.planner;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.ParamSpec;
import com.helpmepatch.action.ParamType;
import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.ReleaseRepository;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.web.NotFoundException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class PlanValidator {
    private static final Set<String> GUARD_METRICS = Set.of("error_rate", "latency_ms");
    private static final Set<String> GUARD_OPS = Set.of("LT", "LTE", "GT", "GTE");

    private final ActionRegistry registry;
    private final FleetService fleet;
    private final ReleaseRepository releases;

    public PlanValidator(ActionRegistry registry, FleetService fleet, ReleaseRepository releases) {
        this.registry = registry;
        this.fleet = fleet;
        this.releases = releases;
    }

    public Plan validate(Plan plan, String sessionId) {
        List<String> errors = new ArrayList<>();
        if (plan == null) {
            throw new PlanInvalidException("plan is null");
        }
        if (plan.clarificationNeeded()) {
            return plan;
        }
        if (plan.steps() == null || plan.steps().isEmpty()) {
            errors.add("steps must not be empty");
            throw new PlanInvalidException(errors);
        }
        if (plan.steps().size() > 6) {
            errors.add("at most 6 steps are allowed");
        }

        for (int i = 0; i < plan.steps().size(); i++) {
            validateStep(plan.steps().get(i), i, sessionId, errors);
        }
        validateOrder(plan.steps(), errors);

        if (!errors.isEmpty()) {
            throw new PlanInvalidException(errors);
        }
        return plan;
    }

    private void validateStep(PlanStep step, int index, String sessionId, List<String> errors) {
        String prefix = "step " + index + ": ";
        Action action = registry.get(step.action()).orElse(null);
        if (action == null) {
            errors.add(prefix + "unknown action " + step.action());
            return;
        }
        Map<String, Object> params = step.params() == null ? Map.of() : step.params();
        Set<String> allowed = new HashSet<>();
        for (ParamSpec spec : action.requiredParams()) {
            allowed.add(spec.name());
            Object value = params.get(spec.name());
            if (value == null) {
                if (spec.required()) {
                    errors.add(prefix + "missing param " + spec.name());
                }
                continue;
            }
            checkType(prefix, spec, value, errors);
        }
        for (String key : params.keySet()) {
            if (!allowed.contains(key)) {
                errors.add(prefix + "unknown param " + key);
            }
        }

        Object service = params.get("service");
        Object env = params.get("env");
        ServiceState state = null;
        if (service != null && env != null) {
            try {
                state = fleet.state(sessionId, String.valueOf(service), String.valueOf(env));
            } catch (NotFoundException e) {
                errors.add(prefix + "unknown service/env " + service + "/" + env);
            }
        }

        if (("deploy".equals(step.action()) || "rollback".equals(step.action()))
            && service != null && params.get("targetVersion") != null) {
            String version = String.valueOf(params.get("targetVersion"));
            String serviceName = String.valueOf(service);
            Release release = releases.find(serviceName, version).orElse(null);
            if (release == null) {
                errors.add(prefix + "unknown version " + version + " for " + serviceName);
            } else {
                if (state != null && version.equals(state.currentVersion())) {
                    errors.add(prefix + "target version equals current version");
                }
                if ("rollback".equals(step.action()) && !release.healthy()) {
                    errors.add(prefix + "rollback target " + version + " is not healthy");
                }
            }
        }

        validateGuard(step.guard(), prefix, errors);
    }

    private void checkType(String prefix, ParamSpec spec, Object value, List<String> errors) {
        if (spec.type() == ParamType.STRING) {
            if (!(value instanceof String)) {
                errors.add(prefix + spec.name() + " must be a string");
            }
            return;
        }
        if (spec.type() == ParamType.ENUM) {
            if (!(value instanceof String) || spec.allowed() == null
                || !spec.allowed().contains(value)) {
                errors.add(prefix + spec.name() + " must be one of " + spec.allowed());
            }
            return;
        }
        if (!(value instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) {
            errors.add(prefix + spec.name() + " must be an integer");
            return;
        }
        int i = n.intValue();
        if (spec.min() != null && i < spec.min()) {
            errors.add(prefix + spec.name() + " must be >= " + spec.min());
        }
        if (spec.max() != null && i > spec.max()) {
            errors.add(prefix + spec.name() + " must be <= " + spec.max());
        }
    }

    private void validateGuard(PlanGuard guard, String prefix, List<String> errors) {
        if (guard == null) {
            return;
        }
        if (!GUARD_METRICS.contains(guard.metric())) {
            errors.add(prefix + "guard metric must be error_rate or latency_ms");
        }
        if (!GUARD_OPS.contains(guard.op())) {
            errors.add(prefix + "guard op must be LT, LTE, GT, or GTE");
        }
        BigDecimal value = guard.value();
        if (value == null) {
            errors.add(prefix + "guard value is required");
            return;
        }
        if ("error_rate".equals(guard.metric())
            && (value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.ONE) > 0)) {
            errors.add(prefix + "error_rate guard must be between 0 and 1");
        }
        if ("latency_ms".equals(guard.metric())
            && (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.valueOf(10000)) > 0)) {
            errors.add(prefix + "latency_ms guard must be between 0 and 10000");
        }
    }

    private void validateOrder(List<PlanStep> steps, List<String> errors) {
        for (int i = 0; i < steps.size(); i++) {
            PlanStep step = steps.get(i);
            Action action = registry.get(step.action()).orElse(null);
            if (action == null) {
                continue;
            }
            Map<String, Object> params = step.params() == null ? Map.of() : step.params();
            if (action.riskTier(params) == RiskTier.READ || action.compensable()) {
                continue;
            }
            for (int j = i + 1; j < steps.size(); j++) {
                Action later = registry.get(steps.get(j).action()).orElse(null);
                if (later == null) {
                    continue;
                }
                Map<String, Object> laterParams = steps.get(j).params() == null
                    ? Map.of() : steps.get(j).params();
                if (later.riskTier(laterParams) != RiskTier.READ) {
                    errors.add("step " + i + ": non-compensable " + step.action()
                        + " must be the last mutating step");
                    break;
                }
            }
        }
    }
}
