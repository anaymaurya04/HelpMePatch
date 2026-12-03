package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ExecutionEngine {
    private static final Logger log = LoggerFactory.getLogger(ExecutionEngine.class);

    private final RunRepository runRepo;
    private final RunStepRepository stepRepo;
    private final ActionRegistry registry;
    private final StepRunner stepRunner;
    private final GuardEvaluator guardEvaluator;
    private final FleetService fleet;
    private final AuditService audit;
    private final RunEventPublisher publisher;
    private final RunStateMachine stateMachine;
    private final CompensationService compensation;
    private final Clock clock;
    private final TaskExecutor runExecutor;

    public ExecutionEngine(RunRepository runRepo, RunStepRepository stepRepo,
                           ActionRegistry registry, StepRunner stepRunner,
                           GuardEvaluator guardEvaluator, FleetService fleet,
                           AuditService audit, RunEventPublisher publisher,
                           RunStateMachine stateMachine, CompensationService compensation,
                           Clock clock, @Qualifier("runExecutor") TaskExecutor runExecutor) {
        this.runRepo = runRepo;
        this.stepRepo = stepRepo;
        this.registry = registry;
        this.stepRunner = stepRunner;
        this.guardEvaluator = guardEvaluator;
        this.fleet = fleet;
        this.audit = audit;
        this.publisher = publisher;
        this.stateMachine = stateMachine;
        this.compensation = compensation;
        this.clock = clock;
        this.runExecutor = runExecutor;
    }

    public void execute(String sessionId, String runId) {
        claim(sessionId, runId);
        executeClaimed(sessionId, runId);
    }

    public void executeAsync(String sessionId, String runId) {
        claim(sessionId, runId);
        runExecutor.execute(() -> {
            try {
                executeClaimed(sessionId, runId);
            } catch (RuntimeException e) {
                log.error("run {} failed asynchronously", runId, e);
                publisher.runComplete(runId, RunStatus.COMPENSATION_FAILED.name(), e.getMessage());
            }
        });
    }

    /** Synchronously wins PLANNED/APPROVED -> RUNNING; throws if another caller already did. */
    public RunStatus claim(String sessionId, String runId) {
        Run run = runRepo.findById(sessionId, runId)
            .orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
        RunStatus from = run.status();
        stateMachine.assertTransition(from, RunStatus.RUNNING);
        if (!runRepo.transition(runId, sessionId, from, RunStatus.RUNNING)) {
            throw new IllegalStateTransitionException("run already moved: " + runId);
        }
        audit.runStarted(run);
        return from;
    }

    void executeClaimed(String sessionId, String runId) {
        Run run = runRepo.findById(sessionId, runId).orElseThrow();
        List<RunStep> steps = stepRepo.findByRun(runId);
        String runOutcome = null;

        try {
            for (int i = 0; i < steps.size(); i++) {
                RunStep step = steps.get(i);
                if (step.guard() != null && !step.guard().isEmpty()) {
                    String service = stringParam(step.params(), "service");
                    String env = stringParam(step.params(), "env");
                    GuardResult guard = guardEvaluator.evaluate(step.guard(),
                        fleet.state(sessionId, service, env == null ? "prod" : env), clock.instant());
                    audit.stepGuard(com.helpmepatch.audit.AuditContext.from(run), step,
                        guardPayload(guard));
                    if (!guard.passed()) {
                        markSkipped(steps, i);
                        runOutcome = "GUARD_NOT_MET";
                        break;
                    }
                }

                Action action = registry.get(step.action()).orElse(null);
                if (action == null) {
                    stepRepo.updateStatus(step.id(), StepStatus.FAILED);
                    stepRepo.updateError(step.id(), "Unknown action " + step.action());
                    audit.stepFailed(com.helpmepatch.audit.AuditContext.from(run), step,
                        "Unknown action " + step.action());
                    compensation.compensate(sessionId, runId, "unknown action at step " + step.stepIndex());
                    return;
                }

                publisher.uiFlash(runId, stringParam(step.params(), "service"),
                    stringParam(step.params(), "env"), "step_start");
                publisher.stepUpdate(runId, step.stepIndex(), "RUNNING", null, null);

                StepOutcome outcome = stepRunner.run(run, step, action);
                publisher.stepUpdate(runId, step.stepIndex(), outcome.status().name(),
                    outcome.result() == null ? null : outcome.result().data(), outcome.error());

                if (outcome.status() == StepStatus.FAILED) {
                    compensation.compensate(sessionId, runId,
                        "step failed: " + step.stepIndex());
                    return;
                }
            }
        } catch (RuntimeException e) {
            log.error("run {} aborted unexpectedly", runId, e);
            compensation.compensate(sessionId, runId, "unexpected failure: " + e.getMessage());
            return;
        }

        finish(run, runOutcome);
    }

    private void finish(Run run, String runOutcome) {
        runRepo.transition(run.id(), run.sessionId(), RunStatus.RUNNING, RunStatus.SUCCEEDED);
        runRepo.updateOutcome(run.id(), runOutcome);
        audit.runFinished(run, RunStatus.SUCCEEDED.name(), runOutcome);
        publisher.runComplete(run.id(), RunStatus.SUCCEEDED.name(), runOutcome);
    }

    private void markSkipped(List<RunStep> steps, int fromIndex) {
        for (int i = fromIndex; i < steps.size(); i++) {
            stepRepo.updateStatus(steps.get(i).id(), StepStatus.SKIPPED);
        }
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params == null ? null : params.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static Map<String, Object> guardPayload(GuardResult guard) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("metric", guard.metric());
        payload.put("op", guard.op());
        payload.put("value", guard.value());
        payload.put("observed", guard.observed());
        payload.put("passed", guard.passed());
        return payload;
    }
}
