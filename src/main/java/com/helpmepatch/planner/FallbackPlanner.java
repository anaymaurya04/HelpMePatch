package com.helpmepatch.planner;

import com.helpmepatch.domain.Release;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class FallbackPlanner {
    private final PlanValidator validator;

    public FallbackPlanner(PlanValidator validator) {
        this.validator = validator;
    }

    public PlanProposal plan(String intent, PlannerSnapshot snapshot, String sessionId) {
        IntentNormalizer.NormalizedIntent normalized = IntentNormalizer.normalize(intent, snapshot);

        Plan plan = switch (normalized.kind()) {
            case IntentNormalizer.INVESTIGATE -> new Plan("Investigate " + normalized.service(),
                reads(normalized), false, null);
            case IntentNormalizer.INVESTIGATE_ROLLBACK -> investigateThenRollback(
                intent, snapshot, normalized);
            case IntentNormalizer.ROLLBACK -> rollbackPlan(intent, snapshot, normalized);
            case IntentNormalizer.DEPLOY -> deployPlan(normalized);
            case IntentNormalizer.SCALE -> scalePlan(normalized);
            case IntentNormalizer.STATUS -> statusPlan(normalized);
            case IntentNormalizer.PAGE -> pagePlan(normalized);
            case IntentNormalizer.ERROR_ONLY -> new Plan(
                "Correlate recent changes for " + normalized.service(),
                List.of(step("correlate_changes", targetParams(normalized))), false, null);
            default -> clarification("Which service and environment should I act on, "
                + "and what outcome do you want?");
        };

        if (plan.clarificationNeeded()) {
            return proposal(plan);
        }
        try {
            Plan checked = validator.validate(plan, sessionId);
            return proposal(checked);
        } catch (PlanInvalidException e) {
            return proposal(clarification("I could not build a safe plan: "
                + String.join("; ", e.errors())));
        }
    }

    private Plan investigateThenRollback(String intent, PlannerSnapshot snapshot,
                                         IntentNormalizer.NormalizedIntent normalized) {
        String target = rollbackTarget(intent, snapshot, normalized);
        if (target == null) {
            return clarification("No healthy rollback target is known for "
                + normalized.service() + "/" + normalized.env() + ".");
        }
        List<PlanStep> steps = new ArrayList<>(reads(normalized));
        Map<String, Object> params = targetParams(normalized);
        params.put("targetVersion", target);
        steps.add(new PlanStep("rollback", params, rollbackGuard(intent)));
        return new Plan("Investigate " + normalized.service() + " and roll back to "
            + target, steps, false, null);
    }

    private Plan rollbackPlan(String intent, PlannerSnapshot snapshot,
                              IntentNormalizer.NormalizedIntent normalized) {
        String target = rollbackTarget(intent, snapshot, normalized);
        if (target == null) {
            return clarification("No healthy rollback target is known for "
                + normalized.service() + "/" + normalized.env() + ".");
        }
        Map<String, Object> params = targetParams(normalized);
        params.put("targetVersion", target);
        return new Plan("Roll back " + normalized.service() + " to " + target,
            List.of(new PlanStep("rollback", params, rollbackGuard(intent))), false, null);
    }

    private Plan deployPlan(IntentNormalizer.NormalizedIntent normalized) {
        if (normalized.targetVersion() == null) {
            return clarification("Which version should I deploy?");
        }
        Map<String, Object> params = targetParams(normalized);
        params.put("targetVersion", normalized.targetVersion());
        return new Plan("Deploy " + normalized.targetVersion() + " of "
            + normalized.service(), List.of(step("deploy", params)), false, null);
    }

    private Plan scalePlan(IntentNormalizer.NormalizedIntent normalized) {
        if (normalized.replicas() == null) {
            return clarification("How many replicas should " + normalized.service()
                + " have?");
        }
        Map<String, Object> params = targetParams(normalized);
        params.put("replicas", normalized.replicas());
        return new Plan("Scale " + normalized.service() + " to "
            + normalized.replicas() + " replicas", List.of(step("scale", params)), false, null);
    }

    private Plan statusPlan(IntentNormalizer.NormalizedIntent normalized) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("message", normalized.message().isEmpty()
            ? "Status update" : normalized.message());
        params.put("severity", normalized.severity());
        if (normalized.service() != null) {
            params.put("service", normalized.service());
        }
        return new Plan("Post a status update", List.of(step("post_status_update", params)),
            false, null);
    }

    private Plan pagePlan(IntentNormalizer.NormalizedIntent normalized) {
        if (normalized.service() == null) {
            return clarification("Which service should I page on-call for?");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("service", normalized.service());
        params.put("message", normalized.message().isEmpty()
            ? "On-call assistance requested" : normalized.message());
        return new Plan("Page on-call for " + normalized.service(),
            List.of(step("page_oncall", params)), false, null);
    }

    private List<PlanStep> reads(IntentNormalizer.NormalizedIntent normalized) {
        Map<String, Object> params = targetParams(normalized);
        return List.of(
            step("correlate_changes", params),
            step("get_status", params),
            step("get_metrics", params),
            step("list_deploys", params));
    }

    private Map<String, Object> targetParams(IntentNormalizer.NormalizedIntent normalized) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("service", normalized.service());
        params.put("env", normalized.env());
        return params;
    }

    private PlanStep step(String action, Map<String, Object> params) {
        return new PlanStep(action, new LinkedHashMap<>(params));
    }

    private String rollbackTarget(String intent, PlannerSnapshot snapshot,
                                  IntentNormalizer.NormalizedIntent normalized) {
        String named = normalized.targetVersion();
        if (named != null && isHealthy(snapshot, normalized.service(),
            normalized.env(), named)) {
            return named;
        }
        return lastHealthy(snapshot, normalized.service(), normalized.env());
    }

    private String lastHealthy(PlannerSnapshot snapshot, String service, String env) {
        return snapshot.services().stream()
            .filter(s -> s.service().equals(service) && s.env().equals(env))
            .map(PlannerSnapshot.ServiceSnapshot::lastHealthyVersion)
            .filter(v -> v != null)
            .findFirst()
            .orElse(null);
    }

    private boolean isHealthy(PlannerSnapshot snapshot, String service, String env,
                              String version) {
        MaterializedRelease release = findRelease(snapshot, service, version);
        return release != null && release.healthy() && matchesEnv(snapshot, service, env);
    }

    private boolean matchesEnv(PlannerSnapshot snapshot, String service, String env) {
        return snapshot.services().stream()
            .anyMatch(s -> s.service().equals(service) && s.env().equals(env));
    }

    private MaterializedRelease findRelease(PlannerSnapshot snapshot, String service,
                                            String version) {
        return snapshot.services().stream()
            .filter(s -> s.service().equals(service))
            .flatMap(s -> s.knownVersions().stream())
            .filter(v -> v.version().equals(version))
            .findFirst()
            .map(v -> new MaterializedRelease(v.version(), v.healthy()))
            .orElse(null);
    }

    private PlanGuard rollbackGuard(String intent) {
        String lower = intent.toLowerCase();
        if (lower.contains("if") && (lower.contains("error") || lower.contains("> 2%"))) {
            return new PlanGuard("error_rate", "GT", new BigDecimal("0.02"));
        }
        return null;
    }

    private Plan clarification(String question) {
        return new Plan("I need a little more information.", List.of(), true, question);
    }

    private PlanProposal proposal(Plan plan) {
        return new PlanProposal("FALLBACK", plan, plan.explanation(),
            plan.clarificationNeeded(), plan.clarificationQuestion());
    }

    private record MaterializedRelease(String version, boolean healthy) {
    }
}
