package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.ActionResult;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.repo.ReleaseRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class DryRunService {
    private static final BigDecimal HEALTHY = new BigDecimal("0.0030");
    private static final BigDecimal UNHEALTHY = new BigDecimal("0.0600");

    private final ActionRegistry registry;
    private final GuardEvaluator guardEvaluator;
    private final FleetService fleet;
    private final DiffBuilder diffBuilder;
    private final ReleaseRepository releases;
    private final AuditService audit;
    private final Clock clock;
    private final PlatformTransactionManager txManager;

    public DryRunService(ActionRegistry registry, GuardEvaluator guardEvaluator,
                         FleetService fleet, DiffBuilder diffBuilder,
                         ReleaseRepository releases, AuditService audit, Clock clock,
                         PlatformTransactionManager txManager) {
        this.registry = registry;
        this.guardEvaluator = guardEvaluator;
        this.fleet = fleet;
        this.diffBuilder = diffBuilder;
        this.releases = releases;
        this.audit = audit;
        this.clock = clock;
        this.txManager = txManager;
    }

    public List<DryRunStep> dryRun(Run run, List<RunStep> steps) {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        List<DryRunStep> out = tx.execute(status -> {
            status.setRollbackOnly();
            List<DryRunStep> results = new ArrayList<>();
            boolean stoppedByGuard = false;
            for (RunStep step : steps) {
                Ctx ctx = new Ctx(run.sessionId(), run.id(), step.id(), step.stepIndex(), true);
                Action action = registry.get(step.action()).orElse(null);
                if (stoppedByGuard) {
                    results.add(new DryRunStep(step.stepIndex(), step.action(), Map.of(), Map.of(),
                        List.of(), null, null, "SKIPPED_BY_GUARD"));
                    continue;
                }
                if (action == null) {
                    results.add(new DryRunStep(step.stepIndex(), step.action(), Map.of(), Map.of(),
                        List.of(), null, null, "UNKNOWN_ACTION"));
                    stoppedByGuard = true;
                    continue;
                }
                Boolean guard = null;
                if (step.guard() != null && !step.guard().isEmpty()) {
                    String service = String.valueOf(step.params().get("service"));
                    Object env = step.params().get("env");
                    var result = guardEvaluator.evaluate(step.guard(),
                        fleet.state(run.sessionId(), service,
                            env == null ? "prod" : String.valueOf(env)), clock.instant());
                    guard = result.passed();
                }
                if (Boolean.FALSE.equals(guard)) {
                    stoppedByGuard = true;
                    results.add(new DryRunStep(step.stepIndex(), step.action(), Map.of(), Map.of(),
                        List.of(), null, false, "GUARD_NOT_MET"));
                    continue;
                }

                Map<String, Object> before = action.snapshot(ctx, step.params());
                ActionResult result = action.execute(ctx, step.params(), step.idempotencyKey());
                if (result == null || !result.ok()) {
                    String error = result == null ? "null result" : result.message();
                    results.add(new DryRunStep(step.stepIndex(), step.action(), before, Map.of(),
                        List.of(), null, guard, error));
                    stoppedByGuard = true;
                    continue;
                }
                Map<String, Object> after = action.snapshot(ctx, step.params());
                results.add(new DryRunStep(step.stepIndex(), step.action(), before, after,
                    diffBuilder.diff(before, after), predictedErrorRate(step), guard, null));
            }
            return results;
        });
        audit.dryRun(run, out);
        return out;
    }

    private BigDecimal predictedErrorRate(RunStep step) {
        if (!step.action().equals("deploy") && !step.action().equals("rollback")) {
            return null;
        }
        Object target = step.params().get("targetVersion");
        if (target == null) {
            return null;
        }
        String service = String.valueOf(step.params().get("service"));
        return releases.find(service, String.valueOf(target))
            .map(Release::healthy)
            .map(healthy -> healthy ? HEALTHY : UNHEALTHY)
            .orElse(null);
    }
}
