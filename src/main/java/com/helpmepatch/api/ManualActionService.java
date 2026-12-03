package com.helpmepatch.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.action.Action;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.action.ParamSpec;
import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.domain.Role;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.domain.Via;
import com.helpmepatch.engine.ExecutionEngine;
import com.helpmepatch.policy.PolicyDecision;
import com.helpmepatch.policy.PolicyEngine;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ManualActionService {
    private final FleetService fleet;
    private final PolicyEngine policy;
    private final RunRepository runs;
    private final RunStepRepository steps;
    private final ExecutionEngine engine;
    private final Clock clock;
    private final ObjectMapper mapper;

    public ManualActionService(FleetService fleet, PolicyEngine policy,
                               RunRepository runs, RunStepRepository steps,
                               ExecutionEngine engine, Clock clock, ObjectMapper mapper) {
        this.fleet = fleet;
        this.policy = policy;
        this.runs = runs;
        this.steps = steps;
        this.engine = engine;
        this.clock = clock;
        this.mapper = mapper;
    }

    public Run createAndStart(Action action, Map<String, Object> params,
                              RequestContext.Values ctx) {
        validateParams(action, params);

        String service = string(params, "service");
        String env = string(params, "env");
        if (service != null) {
            fleet.state(ctx.sessionId(), service, env == null ? "prod" : env);
        }

        Ctx actionCtx = new Ctx(ctx.sessionId(), "manual", "manual", 0, false);
        var preconditions = action.check(actionCtx, params);
        if (!preconditions.ok()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMS",
                preconditions.reason(), null);
        }

        PolicyDecision decision = PolicyDecisionForAction(action, params, ctx);
        if (decision.type().name().equals("DENY")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DENIED",
                decision.denyReason() == null ? "Denied by policy." : decision.denyReason(),
                null);
        }
        if (decision.type().name().equals("NEEDS_APPROVAL")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_REQUIRED",
                "This manual action requires approval.", decision.requiredRole());
        }

        String runId = UUID.randomUUID().toString();
        String stepId = UUID.randomUUID().toString();
        var now = clock.instant();
        Run run = new Run(runId, ctx.sessionId(), "Manual " + action.name(),
            ctx.actor(), ctx.role().name(), Via.MANUAL, Source.MANUAL,
            RunStatus.PLANNED, null, null, null, mapper.createObjectNode(),
            mapper.createObjectNode(), now, now);
        runs.insert(run);

        Map<String, Object> guard = new LinkedHashMap<>();
        RunStep step = new RunStep(stepId, ctx.sessionId(), runId, 0,
            action.name(), params, guard, "ALLOW", StepStatus.PENDING,
            runId + ":0", null, null, null, null, 0);
        steps.insertAll(List.of(step));

        engine.executeAsync(ctx.sessionId(), runId);
        return run;
    }

    private PolicyDecision PolicyDecisionForAction(Action action,
                                                   Map<String, Object> params,
                                                   RequestContext.Values ctx) {
        String env = string(params, "env");
        String service = string(params, "service");
        var state = service == null ? null
            : fleet.state(ctx.sessionId(), service, env == null ? "prod" : env);
        return policy.decide(action, params, state, ctx.role());
    }

    private void validateParams(Action action, Map<String, Object> params) {
        for (ParamSpec spec : action.requiredParams()) {
            if (spec.required() && (params == null || params.get(spec.name()) == null)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMS",
                    "Missing required param: " + spec.name(), null);
            }
        }
    }

    private static String string(Map<String, Object> params, String key) {
        Object value = params == null ? null : params.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
