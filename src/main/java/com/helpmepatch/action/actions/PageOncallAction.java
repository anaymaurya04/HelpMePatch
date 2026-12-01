package com.helpmepatch.action.actions;

import com.helpmepatch.action.*;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.repo.IncidentEventRepository;
import com.helpmepatch.sim.FleetService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.Map;

@Component
public class PageOncallAction implements Action {
    private final FleetService fleet;
    private final IncidentEventRepository events;
    private final Clock clock;

    public PageOncallAction(FleetService fleet, IncidentEventRepository events, Clock clock) {
        this.fleet = fleet;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "page_oncall";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.HIGH;
    }

    @Override
    public boolean compensable() {
        return false;
    }

    @Override
    public List<ParamSpec> requiredParams() {
        return List.of(ParamSpec.string("service", true), ParamSpec.string("message", true));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            String service = Params.requireString(params, "service");
            Params.requireString(params, "message");
            fleet.state(ctx.sessionId(), service, "prod");
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        return Map.of();
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        String service = Params.requireString(params, "service");
        String message = Params.requireString(params, "message");
        events.insert(ctx.sessionId(), "PAGE", service, null, message, key, clock.instant());
        return ActionResult.ok(Map.of("kind", "PAGE"));
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return false;
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        return VerifyResult.pass("page is recorded");
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        return ActionResult.fail("page_oncall is not compensable");
    }
}
