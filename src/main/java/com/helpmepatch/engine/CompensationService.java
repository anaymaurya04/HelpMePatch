package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionResult;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.action.ActionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class CompensationService {
    private static final Logger log = LoggerFactory.getLogger(CompensationService.class);

    private final RunRepository runRepo;
    private final RunStepRepository stepRepo;
    private final ActionRegistry registry;
    private final AuditService audit;
    private final RunEventPublisher publisher;
    private final RunStateMachine stateMachine;

    public CompensationService(RunRepository runRepo, RunStepRepository stepRepo,
                               ActionRegistry registry, AuditService audit,
                               RunEventPublisher publisher, RunStateMachine stateMachine) {
        this.runRepo = runRepo;
        this.stepRepo = stepRepo;
        this.registry = registry;
        this.audit = audit;
        this.publisher = publisher;
        this.stateMachine = stateMachine;
    }

    public void compensate(String sessionId, String runId, String reason) {
        Run run = runRepo.findById(sessionId, runId).orElseThrow();
        if (run.status() != RunStatus.COMPENSATING) {
            stateMachine.assertTransition(run.status(), RunStatus.COMPENSATING);
            runRepo.transition(runId, sessionId, run.status(), RunStatus.COMPENSATING);
        }

        List<RunStep> steps = new ArrayList<>(stepRepo.findByRun(runId));
        boolean failed = false;
        for (int i = steps.size() - 1; i >= 0; i--) {
            RunStep step = steps.get(i);
            if (!isApplied(step)) {
                continue;
            }
            Action action = registry.get(step.action()).orElse(null);
            if (action == null || !action.compensable()) {
                stepRepo.updateStatus(step.id(), StepStatus.NOT_COMPENSABLE);
                continue;
            }
            try {
                ActionResult result = action.compensate(
                    new Ctx(sessionId, runId, step.id(), step.stepIndex(), false),
                    step.params(), step.before(), step.idempotencyKey() + ":comp");
                if (result == null || !result.ok()) {
                    throw new IllegalStateException(
                        result == null ? "null compensation" : result.message());
                }
                stepRepo.updateStatus(step.id(), StepStatus.COMPENSATED);
                audit.compensateStep(run, step, true, null);
            } catch (RuntimeException e) {
                log.warn("compensation failed for step {}", step.id(), e);
                stepRepo.updateStatus(step.id(), StepStatus.FAILED);
                stepRepo.updateError(step.id(), e.getMessage());
                audit.compensateStep(run, step, false, e.getMessage());
                failed = true;
            }
        }

        RunStatus to = failed ? RunStatus.COMPENSATION_FAILED : RunStatus.ROLLED_BACK;
        runRepo.transition(runId, sessionId, RunStatus.COMPENSATING, to);
        runRepo.updateOutcome(runId, reason);
        audit.runFinished(run, to.name(), reason);
        publisher.runComplete(runId, to.name(), reason);
    }

    static boolean isApplied(RunStep step) {
        if (step.before() == null) {
            return false;
        }
        return step.status() == StepStatus.SUCCEEDED
            || step.status() == StepStatus.VERIFYING
            || (step.status() == StepStatus.FAILED && step.after() != null);
    }
}
