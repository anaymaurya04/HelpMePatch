package com.helpmepatch.action.actions;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionResult;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.action.ParamSpec;
import com.helpmepatch.action.Params;
import com.helpmepatch.action.Preconditions;
import com.helpmepatch.action.VerifyResult;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.shop.ShopRuntimeManager;
import com.helpmepatch.shop.ShopTelemetryService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetShopMetricsAction implements Action {
    private final ShopRuntimeManager runtime;
    private final ShopTelemetryService telemetry;

    public GetShopMetricsAction(ShopRuntimeManager runtime, ShopTelemetryService telemetry) {
        this.runtime = runtime;
        this.telemetry = telemetry;
    }

    @Override
    public String name() {
        return "get_shop_metrics";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.READ;
    }

    @Override
    public boolean compensable() {
        return false;
    }

    @Override
    public List<ParamSpec> requiredParams() {
        return List.of(ParamSpec.string("service", true),
            ParamSpec.enumOf("env", true, "prod"));
    }

    @Override
    public Preconditions check(Ctx ctx, Map<String, Object> params) {
        try {
            requireShopTarget(params);
            return runtime.enabled()
                ? Preconditions.pass()
                : Preconditions.fail("Local live shop is disabled");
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
        requireShopTarget(params);
        var metrics = telemetry.snapshot(ctx.sessionId(), runtime.status());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("release_sha", metrics.releaseSha());
        data.put("last_healthy_sha", metrics.lastHealthySha());
        data.put("shopper_requests", metrics.shopperRequests());
        data.put("shopper_failures", metrics.shopperFailures());
        data.put("shopper_error_rate", metrics.shopperErrorRate());
        data.put("latest_probe_requests", metrics.latestProbeRequests());
        data.put("latest_probe_failures", metrics.latestProbeFailures());
        data.put("latest_probe_error_rate", metrics.latestProbeErrorRate());
        data.put("latest_probe_source", metrics.latestProbeSource());
        return ActionResult.ok(data);
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return false;
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        return VerifyResult.pass("Observed shop telemetry was read");
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        return ActionResult.ok(Map.of());
    }

    private static void requireShopTarget(Map<String, Object> params) {
        if (!"payment-service".equals(Params.requireString(params, "service"))) {
            throw new IllegalArgumentException("Only payment-service is connected to the local shop");
        }
        Params.requireEnum(params, "env", "prod");
    }
}
