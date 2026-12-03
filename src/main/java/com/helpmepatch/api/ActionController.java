package com.helpmepatch.api;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.api.dto.ActionDto;
import com.helpmepatch.api.dto.ManualActionRequest;
import com.helpmepatch.api.dto.ParamSpecDto;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.domain.Run;
import com.helpmepatch.policy.PolicyDecision;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class ActionController {
    private final ActionRegistry registry;
    private final ManualActionService manualActions;

    public ActionController(ActionRegistry registry, ManualActionService manualActions) {
        this.registry = registry;
        this.manualActions = manualActions;
    }

    @GetMapping("/api/actions")
    public Map<String, Object> list() {
        List<ActionDto> items = registry.all().stream().map(this::dto).toList();
        return Map.of("items", items);
    }

    @PostMapping("/api/actions/{name}")
    public ResponseEntity<?> run(@PathVariable String name,
                                 @RequestBody(required = false) ManualActionRequest body) {
        var ctx = RequestContext.get();
        Map<String, Object> params = body == null || body.params() == null
            ? Map.of() : body.params();
        Action action = registry.get(name).orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "UNKNOWN_ACTION", "Unknown action: " + name, null));

        if (action.riskTier(params) == RiskTier.READ) {
            var stepCtx = new Ctx(ctx.sessionId(), "manual", "manual", 0, false);
            var pre = action.check(stepCtx, params);
            if (!pre.ok()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMS",
                    pre.reason(), null);
            }
            var result = action.execute(stepCtx, params, "manual:" + UUID.randomUUID());
            if (result == null || !result.ok()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTION_FAILED",
                    result == null ? "Action returned no result." : result.message(), null);
            }
            return ResponseEntity.ok(Map.of("status", "SUCCEEDED", "data", result.data()));
        }

        Run run = manualActions.createAndStart(action, params, ctx);
        return ResponseEntity.accepted().body(Map.of(
            "run_id", run.id(), "status", run.status().name()));
    }

    private ActionDto dto(Action action) {
        List<ParamSpecDto> params = action.requiredParams().stream()
            .map(spec -> new ParamSpecDto(spec.name(), spec.type().name(), spec.required(),
                spec.min(), spec.max(), spec.allowed()))
            .toList();
        RiskTier tier;
        try {
            tier = action.riskTier(Map.of());
        } catch (RuntimeException e) {
            tier = RiskTier.HIGH;
        }
        return new ActionDto(action.name(), tier.name(), action.compensable(), params);
    }

    static PolicyDecision decisionToException(PolicyDecision decision) {
        return decision;
    }
}
