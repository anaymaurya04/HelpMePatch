package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.policy.PolicyDecision;
import com.helpmepatch.policy.PolicyEngine;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class UndoService {
    private final RunRepository runRepo;
    private final RunStepRepository stepRepo;
    private final ActionRegistry registry;
    private final PolicyEngine policy;
    private final FleetService fleet;
    private final AuditService audit;
    private final CompensationService compensation;

    public UndoService(RunRepository runRepo, RunStepRepository stepRepo,
                       ActionRegistry registry, PolicyEngine policy, FleetService fleet,
                       AuditService audit, CompensationService compensation) {
        this.runRepo = runRepo;
        this.stepRepo = stepRepo;
        this.registry = registry;
        this.policy = policy;
        this.fleet = fleet;
        this.audit = audit;
        this.compensation = compensation;
    }

    public void undo(String sessionId, String runId, Role role, String actor) {
        Run run = runRepo.findById(sessionId, runId)
            .orElseThrow(() -> new UndoNotPossibleException("run not found"));
        if (run.status() != RunStatus.SUCCEEDED) {
            throw new UndoNotPossibleException("only succeeded runs can be undone");
        }

        List<Inverse> inverses = buildInverses(sessionId, runId);
        if (inverses.isEmpty()) {
            throw new UndoNotPossibleException("nothing to undo");
        }

        List<PolicyDecision> decisions = new ArrayList<>();
        for (Inverse inverse : inverses) {
            Action action = registry.get(inverse.action()).orElse(null);
            if (action == null) {
                throw new UndoNotPossibleException("unknown inverse action " + inverse.action());
            }
            ServiceState state = stateFor(sessionId, inverse.params());
            decisions.add(policy.decide(action, inverse.params(), state, role));
        }

        List<PolicyDecision> blocked = decisions.stream()
            .filter(d -> d.type() != com.helpmepatch.domain.VerdictType.ALLOW)
            .toList();
        if (!blocked.isEmpty()) {
            Role required = blocked.stream()
                .map(PolicyDecision::requiredRole)
                .filter(Objects::nonNull)
                .max(Comparator.comparingInt(r -> r.rank))
                .orElse(Role.release_lead);
            throw new UndoForbiddenException(required);
        }

        audit.undoRequested(sessionId, actor, role.name(), runId);
        compensation.compensate(sessionId, runId, "undo");
    }

    private List<Inverse> buildInverses(String sessionId, String runId) {
        List<RunStep> steps = stepRepo.findByRun(runId);
        List<Inverse> inverses = new ArrayList<>();
        for (int i = steps.size() - 1; i >= 0; i--) {
            RunStep step = steps.get(i);
            if (!CompensationService.isApplied(step)) {
                continue;
            }
            Action action = registry.get(step.action()).orElse(null);
            if (action == null || action.riskTier(step.params()) == RiskTier.READ) {
                continue;
            }
            switch (step.action()) {
                case "deploy", "rollback" -> {
                    String inverse = step.action().equals("deploy") ? "rollback" : "deploy";
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("service", step.params().get("service"));
                    params.put("env", step.params().get("env"));
                    params.put("targetVersion", step.before().get("current_version"));
                    inverses.add(new Inverse(inverse, params));
                }
                case "scale" -> {
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("service", step.params().get("service"));
                    params.put("env", step.params().get("env"));
                    params.put("replicas", ((Number) step.before().get("replicas")).intValue());
                    inverses.add(new Inverse("scale", params));
                }
                case "post_status_update" -> {
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("message", "RETRACTED: " + step.params().get("message"));
                    params.put("severity", "INFO");
                    if (step.params().get("service") != null) {
                        params.put("service", step.params().get("service"));
                    }
                    inverses.add(new Inverse("post_status_update", params));
                }
                case "page_oncall" -> throw new UndoNotPossibleException("page_oncall is not compensable");
                default -> {
                    // Reads and unknown non-mutating actions are skipped.
                }
            }
        }
        return inverses;
    }

    private ServiceState stateFor(String sessionId, Map<String, Object> params) {
        Object service = params.get("service");
        if (service == null) {
            return null;
        }
        Object env = params.get("env");
        return fleet.state(sessionId, String.valueOf(service),
            env == null ? "prod" : String.valueOf(env));
    }

    private record Inverse(String action, Map<String, Object> params) {
    }
}
