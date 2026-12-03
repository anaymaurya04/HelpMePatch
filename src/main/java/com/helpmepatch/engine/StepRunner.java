package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionResult;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.action.PartialApplyAction;
import com.helpmepatch.action.Preconditions;
import com.helpmepatch.action.VerifyResult;
import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.config.Sleeper;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.repo.RunStepRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

@Service
public class StepRunner {
    private static final int MAX_ATTEMPTS = 3;

    private final RunStepRepository runStepRepo;
    private final ChaosService chaos;
    private final AuditService audit;
    private final Sleeper sleeper;
    private final long settleMs;
    private final TransactionTemplate stepTx;

    public StepRunner(RunStepRepository runStepRepo, ChaosService chaos, AuditService audit,
                      Sleeper sleeper, PlatformTransactionManager txManager,
                      @Value("${helpmepatch.run.settle-ms:3000}") long settleMs) {
        this.runStepRepo = runStepRepo;
        this.chaos = chaos;
        this.audit = audit;
        this.sleeper = sleeper;
        this.settleMs = settleMs;
        this.stepTx = new TransactionTemplate(txManager);
        this.stepTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public StepOutcome run(Ctx ctx, RunStep step, Action action) {
        return run(ctx, step, action,
            new AuditContext(ctx.sessionId(), "system", "system", "SYSTEM"));
    }

    public StepOutcome run(Run run, RunStep step, Action action) {
        Ctx ctx = new Ctx(run.sessionId(), run.id(), step.id(), step.stepIndex(), false);
        return run(ctx, step, action, AuditContext.from(run));
    }

    private StepOutcome run(Ctx ctx, RunStep step, Action action, AuditContext auditCtx) {
        Preconditions pre = action.check(ctx, step.params());
        if (!pre.ok()) {
            runStepRepo.updateError(step.id(), pre.reason());
            runStepRepo.updateStatus(step.id(), StepStatus.FAILED);
            audit.stepFailed(auditCtx, step, pre.reason());
            return new StepOutcome(StepStatus.FAILED, null, pre.reason(), 0);
        }

        Map<String, Object> before = action.snapshot(ctx, step.params());
        runStepRepo.updateBefore(step.id(), before);
        runStepRepo.updateStatus(step.id(), StepStatus.RUNNING);
        int attempts = 0;

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            attempts = attempt;
            runStepRepo.updateAttempts(step.id(), attempt);
            try {
                chaos.beforeApply(action, ctx, step.params());
                ActionResult result = executeInTx(ctx, step, action);
                chaos.afterApply(action, ctx, step.params());
                return finishVerify(ctx, step, action, before, result, attempts, auditCtx);
            } catch (ApplyTimeoutException ambiguous) {
                if (action.reconcile(ctx, step.params(), before)) {
                    audit.stepReconciled(auditCtx, step);
                    return finishVerify(ctx, step, action, before,
                        ActionResult.ok(Map.of("reconciled", true)), attempts, auditCtx);
                }
                audit.stepRetry(auditCtx, step, "reconcile mismatch");
            } catch (TransientException transientError) {
                audit.stepRetry(auditCtx, step, transientError.getMessage());
            } catch (RuntimeException failure) {
                runStepRepo.updateError(step.id(), failure.getMessage());
                runStepRepo.updateStatus(step.id(), StepStatus.FAILED);
                audit.stepFailed(auditCtx, step, failure.getMessage());
                return new StepOutcome(StepStatus.FAILED, null, failure.getMessage(), attempts);
            }
            if (attempt < MAX_ATTEMPTS) {
                sleeper.sleep(attempt == 1 ? 250 : 500);
            }
        }

        runStepRepo.updateError(step.id(), "failed after 3 attempts");
        runStepRepo.updateStatus(step.id(), StepStatus.FAILED);
        audit.stepFailed(auditCtx, step, "failed after 3 attempts");
        return new StepOutcome(StepStatus.FAILED, null, "failed after 3 attempts", attempts);
    }

    private ActionResult executeInTx(Ctx ctx, RunStep step, Action action) {
        return stepTx.execute(status -> {
            ActionResult result;
            if (chaos.isPartial(action, ctx, step.params()) && action instanceof PartialApplyAction partial) {
                result = partial.executePartial(ctx, step.params(), step.idempotencyKey());
            } else {
                result = action.execute(ctx, step.params(), step.idempotencyKey());
            }
            if (result == null || !result.ok()) {
                throw new TransientException(result == null ? "null result" : result.message());
            }
            return result;
        });
    }

    private StepOutcome finishVerify(Ctx ctx, RunStep step, Action action,
                                     Map<String, Object> before, ActionResult result,
                                     int attempts, AuditContext auditCtx) {
        runStepRepo.updateStatus(step.id(), StepStatus.VERIFYING);
        audit.stepExecute(auditCtx, step,
            result == null ? Map.of() : result.data());
        Map<String, Object> after = action.snapshot(ctx, step.params());
        runStepRepo.updateAfter(step.id(), after);
        sleeper.sleep(settleMs);
        VerifyResult verify = action.verify(ctx, step.params());
        audit.stepVerify(auditCtx, step, verify);
        if (!verify.passed()) {
            runStepRepo.updateError(step.id(), verify.detail());
            runStepRepo.updateStatus(step.id(), StepStatus.FAILED);
            return new StepOutcome(StepStatus.FAILED, result, verify.detail(), attempts);
        }
        runStepRepo.updateResult(step.id(), result == null ? Map.of() : result.data());
        runStepRepo.updateStatus(step.id(), StepStatus.SUCCEEDED);
        return new StepOutcome(StepStatus.SUCCEEDED, result, null, attempts);
    }
}
