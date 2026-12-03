package com.helpmepatch.api;

import com.helpmepatch.api.dto.ApproveRequest;
import com.helpmepatch.api.dto.RunDetailDto;
import com.helpmepatch.api.dto.RunSummaryDto;
import com.helpmepatch.api.dto.StepDto;
import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.engine.ExecutionEngine;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.audit.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class RunController {
    private final RunRepository runs;
    private final RunStepRepository steps;
    private final ExecutionEngine engine;
    private final AuditService audit;

    public RunController(RunRepository runs, RunStepRepository steps,
                         ExecutionEngine engine, AuditService audit) {
        this.runs = runs;
        this.steps = steps;
        this.engine = engine;
        this.audit = audit;
    }

    @GetMapping("/api/runs")
    public Map<String, Object> list(@RequestParam(defaultValue = "20") int limit) {
        int capped = Math.max(1, Math.min(limit, 100));
        String sessionId = RequestContext.get().sessionId();
        List<RunSummaryDto> items = runs.listBySession(sessionId, capped).stream()
            .map(r -> new RunSummaryDto(r.id(), r.goal(), r.actor(), r.role(), r.via().name(),
                r.source().name(), r.status().name(), r.outcome(),
                r.createdAt(), r.updatedAt()))
            .toList();
        return Map.of("items", items);
    }

    @GetMapping("/api/runs/{id}")
    public RunDetailDto detail(@PathVariable String id) {
        String sessionId = RequestContext.get().sessionId();
        Run run = runs.findById(sessionId, id).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND",
                "Run not found.", null));
        List<StepDto> stepDtos = steps.findByRun(id).stream()
            .map(s -> new StepDto(s.id(), s.stepIndex(), s.action(), s.params(),
                s.guard(), s.verdict(), s.status().name(), s.before(), s.after(),
                s.result(), s.errorMessage(), s.attempts()))
            .toList();
        return new RunDetailDto(run.id(), run.goal(), run.actor(), run.role(),
            run.via().name(), run.source().name(), run.status().name(), run.outcome(),
            run.approvedBy(), run.approverRole(), run.plan(), run.verdicts(),
            stepDtos, run.createdAt(), run.updatedAt());
    }

    @PostMapping("/api/runs/{id}/execute")
    public ResponseEntity<Map<String, Object>> execute(@PathVariable String id) {
        var ctx = RequestContext.get();
        Run run = runs.findById(ctx.sessionId(), id).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND",
                "Run not found.", null));
        if (run.status() == RunStatus.AWAITING_APPROVAL) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_REQUIRED",
                "This run needs approval before execution.", requiredRole(run));
        }
        if (run.status() != RunStatus.PLANNED && run.status() != RunStatus.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATE",
                "Run is " + run.status() + "; only PLANNED or APPROVED can execute.", null);
        }
        engine.executeAsync(ctx.sessionId(), id);
        return ResponseEntity.accepted().body(Map.of("run_id", id, "status", "RUNNING"));
    }

    @PostMapping("/api/runs/{id}/approve")
    public ResponseEntity<Map<String, Object>> approve(
        @PathVariable String id,
        @RequestBody(required = false) ApproveRequest body) {
        var ctx = RequestContext.get();
        Run run = runs.findById(ctx.sessionId(), id).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND",
                "Run not found.", null));
        if (run.status() != RunStatus.AWAITING_APPROVAL) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATE",
                "Only AWAITING_APPROVAL runs can be approved.", null);
        }
        Role required = requiredRole(run);
        if (!ctx.role().atLeast(required)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_REQUIRED",
                "Approval by " + required.name() + " required.", required);
        }
        if (ctx.actor().equals(run.actor())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SELF_APPROVAL",
                "The requester cannot approve their own run.", null);
        }
        if (!runs.approve(id, ctx.sessionId(), ctx.actor(), ctx.role().name())) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATE",
                "Run already approved or moved.", null);
        }
        Run approved = runs.findById(ctx.sessionId(), id).orElse(run);
        audit.approvalGranted(approved, ctx.actor(), ctx.role().name(),
            body == null ? null : body.note());
        engine.executeAsync(ctx.sessionId(), id);
        return ResponseEntity.accepted().body(Map.of("run_id", id, "status", "RUNNING"));
    }

    @PostMapping("/api/runs/{id}/reject")
    public ResponseEntity<Map<String, Object>> reject(@PathVariable String id) {
        var ctx = RequestContext.get();
        Run run = runs.findById(ctx.sessionId(), id).orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND",
                "Run not found.", null));
        if (run.status() != RunStatus.AWAITING_APPROVAL) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATE",
                "Only AWAITING_APPROVAL runs can be rejected.", null);
        }
        Role required = requiredRole(run);
        if (!ctx.role().atLeast(required)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_REQUIRED",
                "Approval by " + required.name() + " required.", required);
        }
        if (!runs.transition(id, ctx.sessionId(), RunStatus.AWAITING_APPROVAL,
            RunStatus.CANCELLED)) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATE",
                "Run already moved.", null);
        }
        Run cancelled = runs.findById(ctx.sessionId(), id).orElse(run);
        audit.approvalRejected(cancelled, ctx.actor(), ctx.role().name(), "Rejected");
        return ResponseEntity.ok().body(Map.of("run_id", id, "status", "CANCELLED"));
    }

    private Role requiredRole(Run run) {
        if (run.approverRole() != null) {
            return Role.valueOf(run.approverRole());
        }
        if (run.verdicts() != null && run.verdicts().get("required_role") != null
            && !run.verdicts().get("required_role").isNull()) {
            return Role.valueOf(run.verdicts().get("required_role").asText());
        }
        return Role.admin;
    }
}
