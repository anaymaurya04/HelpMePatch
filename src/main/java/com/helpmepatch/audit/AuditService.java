package com.helpmepatch.audit;

import com.helpmepatch.action.VerifyResult;
import com.helpmepatch.domain.AuditEntry;
import com.helpmepatch.domain.ChaosConfig;
import com.helpmepatch.domain.EventType;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.policy.PolicyDecision;
import com.helpmepatch.repo.AuditRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final AuditRepository auditRepo;
    private final CanonicalJson canonicalJson;

    public AuditService(JdbcTemplate jdbc, AuditRepository auditRepo, CanonicalJson canonicalJson) {
        this.jdbc = jdbc;
        this.auditRepo = auditRepo;
        this.canonicalJson = canonicalJson;
    }

    @Transactional
    public AuditEntry append(AuditContext ctx, EventType type,
                             String runId, String stepId, Map<String, Object> payload) {
        jdbc.query("select pg_advisory_xact_lock(hashtext(?)::bigint)",
            new Object[]{ctx.sessionId()}, rs -> {
            });

        AuditEntry latest = auditRepo.latest(ctx.sessionId()).orElse(null);
        int seq = latest == null ? 1 : latest.sessionSeq() + 1;
        String prev = latest == null ? HashChain.genesis(ctx.sessionId()) : latest.entryHash();
        String payloadText = canonicalJson.write(payload);
        String hash = HashChain.entryHash(prev, ctx.sessionId(), seq, runId, stepId,
            ctx.actor(), ctx.role(), ctx.via(), type.name(), payloadText);

        return auditRepo.insert(new AuditEntry(0, ctx.sessionId(), seq, runId, stepId,
            ctx.actor(), ctx.role(), ctx.via(), type.name(), payloadText, prev, hash,
            Instant.now()));
    }

    public AuditEntry runStarted(Run run) {
        return append(AuditContext.from(run), EventType.RUN_STARTED, run.id(), null,
            Map.of("status", "RUNNING"));
    }

    public AuditEntry runFinished(Run run, String status, String outcome) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", status);
        payload.put("outcome", outcome);
        return append(AuditContext.from(run), EventType.RUN_FINISHED, run.id(), null, payload);
    }

    public AuditEntry stepExecute(AuditContext ctx, RunStep step, Map<String, Object> data) {
        return append(ctx, EventType.STEP_EXECUTE, step.runId(), step.id(),
            Map.of("action", step.action(), "step_index", step.stepIndex(),
                "data", data == null ? Map.of() : data));
    }

    public AuditEntry stepRetry(AuditContext ctx, RunStep step, String reason) {
        return append(ctx, EventType.STEP_RETRY, step.runId(), step.id(),
            Map.of("reason", reason == null ? "" : reason));
    }

    public AuditEntry stepReconciled(AuditContext ctx, RunStep step) {
        return append(ctx, EventType.STEP_RECONCILED, step.runId(), step.id(),
            Map.of("step_index", step.stepIndex()));
    }

    public AuditEntry stepVerify(AuditContext ctx, RunStep step, VerifyResult result) {
        return append(ctx, EventType.STEP_VERIFY, step.runId(), step.id(),
            Map.of("passed", result.passed(), "detail", result.detail() == null ? "" : result.detail()));
    }

    public AuditEntry stepFailed(AuditContext ctx, RunStep step, String error) {
        return append(ctx, EventType.STEP_FAILED, step.runId(), step.id(),
            Map.of("error", error == null ? "" : error));
    }

    public AuditEntry stepGuard(AuditContext ctx, RunStep step, Map<String, Object> guard) {
        return append(ctx, EventType.STEP_GUARD, step.runId(), step.id(), guard);
    }

    public AuditEntry compensateStep(Run run, RunStep step, boolean ok, String error) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", ok);
        payload.put("error", error);
        return append(AuditContext.from(run), EventType.COMPENSATE_STEP, run.id(), step.id(), payload);
    }

    public AuditEntry dryRun(Run run, Object steps) {
        return append(AuditContext.from(run), EventType.DRY_RUN, run.id(), null,
            Map.of("steps", steps == null ? List.of() : steps));
    }

    public AuditEntry policyDecision(Run run, int stepIndex, PolicyDecision decision) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("step_index", stepIndex);
        payload.put("verdict", decision.display());
        payload.put("rule_id", decision.ruleId());
        payload.put("deny_reason", decision.denyReason());
        payload.put("suggested_alternative", decision.suggestedAlternative());
        return append(AuditContext.from(run), EventType.POLICY_DECISION, run.id(), null, payload);
    }

    public AuditEntry planGenerated(Run run, String source, boolean cached, int steps,
                                    boolean clarificationNeeded) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        payload.put("cached", cached);
        payload.put("steps", steps);
        payload.put("clarification_needed", clarificationNeeded);
        return append(AuditContext.from(run), EventType.PLAN_GENERATED, run.id(), null, payload);
    }

    public AuditEntry intentReceived(AuditContext ctx, String prompt) {
        return append(ctx, EventType.INTENT_RECEIVED, null, null, Map.of("prompt", prompt));
    }

    public AuditEntry approvalGranted(Run run, String actor, String role, String note) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("approved_by", actor);
        payload.put("approver_role", role);
        payload.put("note", note);
        return append(AuditContext.from(run), EventType.APPROVAL_GRANTED, run.id(), null, payload);
    }

    public AuditEntry approvalRejected(Run run, String actor, String role, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rejected_by", actor);
        payload.put("rejector_role", role);
        payload.put("reason", reason);
        return append(AuditContext.from(run), EventType.APPROVAL_REJECTED, run.id(), null, payload);
    }

    public AuditEntry undoRequested(String sessionId, String actor, String role, String runId) {
        return append(new AuditContext(sessionId, actor, role, "INTENT"),
            EventType.UNDO_REQUESTED, runId, null, Map.of("run_id", runId));
    }

    public AuditEntry chaosConfigured(String sessionId, String actor, String role, ChaosConfig config) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", config.actionName());
        payload.put("fault_mode", config.faultMode().name());
        payload.put("remaining_failures", config.remainingFailures());
        payload.put("delay_ms", config.delayMs());
        return append(new AuditContext(sessionId, actor, role, "SYSTEM"),
            EventType.CHAOS_CONFIGURED, null, null, payload);
    }

    public AuditEntry simulatorReset(String sessionId) {
        return append(AuditContext.system(sessionId), EventType.SIMULATOR_RESET, null, null,
            Map.of("reset_at", Instant.now().toString()));
    }

    public AuditEntry fleetEntryAdded(AuditContext ctx, String service, String env, String version) {
        return append(ctx, EventType.FLEET_ENTRY_ADDED, null, null,
            Map.of("service", service, "env", env, "version", version));
    }

    public AuditEntry fleetEntryRemoved(AuditContext ctx, String service, String env) {
        return append(ctx, EventType.FLEET_ENTRY_REMOVED, null, null,
            Map.of("service", service, "env", env, "history_preserved", true));
    }

    public List<AuditEntry> list(String sessionId) {
        return auditRepo.list(sessionId);
    }

}
