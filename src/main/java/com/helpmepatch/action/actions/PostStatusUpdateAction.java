package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.repo.IncidentEventRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class PostStatusUpdateAction implements Action {
    private final FleetService fleet;
    private final IncidentEventRepository events;
    private final Clock clock;

    public PostStatusUpdateAction(FleetService fleet, IncidentEventRepository events, Clock clock) {
        this.fleet = fleet;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "post_status_update";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.LOW;
    }

    @Override
    public boolean compensable() {
        return true;
    }

    @Override
    public List<ParamSpec> requiredParams() {
        return List.of(ParamSpec.string("message", true),
            ParamSpec.enumOf("severity", true, "INFO", "WARN", "CRIT"),
            ParamSpec.string("service", false));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            String message = Params.requireString(params, "message");
            if (message.length() > 500) {
                return Preconditions.fail("message must be 500 characters or less");
            }
            Params.requireEnum(params, "severity", "INFO", "WARN", "CRIT");
            String service = Params.optionalString(params, "service");
            if (service != null) {
                fleet.state(ctx.sessionId(), service, "prod");
            }
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("message", Params.optionalString(params, "message"));
        snapshot.put("severity", Params.optionalString(params, "severity"));
        snapshot.put("service", Params.optionalString(params, "service"));
        return snapshot;
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        String message = Params.requireString(params, "message");
        String severity = Params.requireEnum(params, "severity", "INFO", "WARN", "CRIT");
        String service = Params.optionalString(params, "service");
        events.insert(ctx.sessionId(), "STATUS_UPDATE", service, severity, message, key, clock.instant());
        return ActionResult.ok(Map.of("kind", "STATUS_UPDATE", "message", message));
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return false;
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        return VerifyResult.pass("status update is recorded");
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        String message = Params.requireString(params, "message");
        String service = Params.optionalString(params, "service");
        events.insert(ctx.sessionId(), "RETRACTION", service, null,
            "RETRACTED: " + message, key, clock.instant());
        return ActionResult.ok(Map.of("kind", "RETRACTION"));
    }
}
