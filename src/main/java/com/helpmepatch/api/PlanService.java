package com.helpmepatch.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.api.dto.DryRunStepDto;
import com.helpmepatch.api.dto.ChangeDto;
import com.helpmepatch.api.dto.PlanResponse;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.domain.Via;
import com.helpmepatch.domain.VerdictType;
import com.helpmepatch.engine.DryRunService;
import com.helpmepatch.engine.DryRunStep;
import com.helpmepatch.planner.Plan;
import com.helpmepatch.planner.PlanProposal;
import com.helpmepatch.planner.PlanResolver;
import com.helpmepatch.planner.PlanStep;
import com.helpmepatch.planner.PlanValidator;
import com.helpmepatch.planner.PlannerService;
import com.helpmepatch.planner.ResolvedPlan;
import com.helpmepatch.policy.PlanVerdict;
import com.helpmepatch.policy.PlanVerdictAggregator;
import com.helpmepatch.policy.PolicyDecision;
import com.helpmepatch.policy.PolicyEngine;
import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PlanService {
    private final PlannerService planner;
    private final PlanResolver resolver;
    private final PlanValidator validator;
    private final PolicyEngine policy;
    private final PlanVerdictAggregator verdictAggregator;
    private final FleetService fleet;
    private final DryRunService dryRun;
    private final RunRepository runs;
    private final RunStepRepository runSteps;
    private final AuditService audit;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final ActionRegistry actions;

    public PlanService(PlannerService planner, PlanResolver resolver, PlanValidator validator,
                       PolicyEngine policy, PlanVerdictAggregator verdictAggregator,
                       FleetService fleet, DryRunService dryRun, RunRepository runs,
                       RunStepRepository runSteps, AuditService audit,
                       ObjectMapper mapper, Clock clock, ActionRegistry actions) {
        this.planner = planner;
        this.resolver = resolver;
        this.validator = validator;
        this.policy = policy;
        this.verdictAggregator = verdictAggregator;
        this.fleet = fleet;
        this.dryRun = dryRun;
        this.runs = runs;
        this.runSteps = runSteps;
        this.audit = audit;
        this.mapper = mapper;
        this.clock = clock;
        this.actions = actions;
    }

    public PlanResponse createPlan(String prompt, RequestContext.Values ctx) {
        audit.intentReceived(new AuditContext(ctx.sessionId(), ctx.actor(),
            ctx.role().name(), "INTENT"), prompt);
        PlanProposal proposal = planner.propose(prompt, ctx.sessionId());

        if (proposal.clarificationNeeded() || proposal.plan() == null) {
            return new PlanResponse(null, null, proposal.source(),
                proposal.explanation(), mapper.valueToTree(proposal.plan()),
                null, null, null, List.of(), true,
                proposal.clarificationQuestion(), ctx.actor());
        }

        ResolvedPlan resolved = resolver.resolve(proposal.plan(), ctx.sessionId());
        if (!resolved.errors().isEmpty()) {
            throw new com.helpmepatch.planner.PlanInvalidException(resolved.errors());
        }
        Plan finalPlan = validator.validate(resolved.plan(), ctx.sessionId());

        String runId = UUID.randomUUID().toString();
        String verdictJson = null;
        var now = clock.instant();
        Run run = new Run(runId, ctx.sessionId(), prompt, ctx.actor(), ctx.role().name(),
            Via.INTENT, Source.valueOf(proposal.source()), RunStatus.PLANNED,
            null, null, null, mapper.valueToTree(finalPlan),
            mapper.createObjectNode(), now, now);
        runs.insert(run);

        List<PolicyDecision> decisions = new ArrayList<>();
        List<RunStep> steps = new ArrayList<>();
        for (int i = 0; i < finalPlan.steps().size(); i++) {
            PlanStep planStep = finalPlan.steps().get(i);
            String service = string(planStep.params(), "service");
            String env = string(planStep.params(), "env");
            var state = service == null ? null
                : fleet.state(ctx.sessionId(), service, env == null ? "prod" : env);
            var action = com.helpmepatch.action.ActionRegistry.class;
            var actionObject = actions.get(planStep.action())
                .orElseThrow(() -> new com.helpmepatch.planner.PlanInvalidException(
                    List.of("Unknown action " + planStep.action())));
            PolicyDecision decision = policy.decide(actionObject, planStep.params(),
                state, ctx.role());
            decisions.add(decision);
            audit.policyDecision(run, i, decision);

            Map<String, Object> guard = planStep.guard() == null ? Map.of()
                : Map.of("metric", planStep.guard().metric(),
                    "op", planStep.guard().op(), "value", planStep.guard().value());
            String stepId = UUID.randomUUID().toString();
            steps.add(new RunStep(stepId, ctx.sessionId(), runId, i,
                planStep.action(), planStep.params(), guard, decision.display(),
                StepStatus.PENDING, runId + ":" + i, null, null, null, null, 0));
        }
        runSteps.insertAll(steps);

        PlanVerdict verdict = verdictAggregator.aggregate(decisions);
        Map<String, Object> verdictMap = verdictMap(verdict);
        runs.updateVerdicts(runId, ctx.sessionId(), mapper.valueToTree(verdictMap));
        RunStatus finalStatus = verdict.overall() == VerdictType.DENY
            ? RunStatus.DENIED
            : verdict.overall() == VerdictType.NEEDS_APPROVAL
                ? RunStatus.AWAITING_APPROVAL : RunStatus.PLANNED;
        if (finalStatus != RunStatus.PLANNED) {
            runs.transition(runId, ctx.sessionId(), RunStatus.PLANNED, finalStatus);
            run = runs.findById(ctx.sessionId(), runId).orElse(run);
        }

        List<DryRunStep> dry = dryRun.dryRun(run, steps);
        audit.planGenerated(run, proposal.source(), false, steps.size(), false);

        return new PlanResponse(runId, finalStatus.name(), proposal.source(),
            finalPlan.explanation(), mapper.valueToTree(finalPlan),
            mapper.valueToTree(verdictMap),
            finalStatus == RunStatus.DENIED ? "DENY"
                : finalStatus == RunStatus.AWAITING_APPROVAL ? "NEEDS_APPROVAL" : "ALLOW",
            verdict.requiredRole() == null ? null : verdict.requiredRole().name(),
            dry.stream().map(this::dryDto).toList(), false, null, ctx.actor());
    }

    private Map<String, Object> verdictMap(PlanVerdict verdict) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("overall", verdict.overall().name());
        result.put("required_role", verdict.requiredRole() == null
            ? null : verdict.requiredRole().name());
        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 0; i < verdict.steps().size(); i++) {
            PolicyDecision d = verdict.steps().get(i);
            steps.add(Map.of("step_index", i, "verdict", d.display(),
                "rule_id", d.ruleId()));
        }
        result.put("steps", steps);
        return result;
    }

    private DryRunStepDto dryDto(DryRunStep step) {
        return new DryRunStepDto(step.stepIndex(), step.action(), step.before(),
            step.after(),
            step.changes().stream()
                .map(c -> new ChangeDto(c.field(), c.from(), c.to()))
                .toList(),
            step.predictedErrorRate(), step.guardResult(), step.error());
    }

    private static String string(Map<String, Object> params, String key) {
        Object value = params == null ? null : params.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
