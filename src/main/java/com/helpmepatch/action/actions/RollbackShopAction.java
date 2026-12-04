package com.helpmepatch.action.actions;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.ActionResult;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.action.ParamSpec;
import com.helpmepatch.action.Params;
import com.helpmepatch.action.Preconditions;
import com.helpmepatch.action.VerifyResult;
import com.helpmepatch.domain.RiskTier;
import com.helpmepatch.shop.ShopProbeResult;
import com.helpmepatch.shop.ShopProbeService;
import com.helpmepatch.shop.ShopRequestSource;
import com.helpmepatch.shop.ShopRuntimeManager;
import com.helpmepatch.shop.ShopTelemetryService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class RollbackShopAction implements Action {
    private final ShopRuntimeManager runtime;
    private final ShopProbeService probes;
    private final ShopTelemetryService telemetry;

    public RollbackShopAction(ShopRuntimeManager runtime, ShopProbeService probes,
                              ShopTelemetryService telemetry) {
        this.runtime = runtime;
        this.probes = probes;
        this.telemetry = telemetry;
    }

    @Override
    public String name() {
        return "rollback_shop";
    }

    @Override
    public RiskTier riskTier(Map<String, Object> params) {
        return RiskTier.MEDIUM;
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
            if (!runtime.enabled()) {
                return Preconditions.fail("Local live shop is disabled");
            }
            var metrics = telemetry.snapshot(ctx.sessionId(), runtime.status());
            if (metrics.shopperFailures() == 0 && metrics.latestProbeFailures() == 0) {
                return Preconditions.fail("No failed shop requests have been observed");
            }
            runtime.previewRollback();
            return Preconditions.pass();
        } catch (RuntimeException e) {
            return Preconditions.fail(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> snapshot(Ctx ctx, Map<String, Object> params) {
        try {
            return runtime.previewRollback();
        } catch (RuntimeException e) {
            // The engine snapshots again after execute, when the shop is already reverted.
            // A non-previewable state must not fail an otherwise successful rollback.
            Map<String, Object> state = new java.util.LinkedHashMap<>(runtime.status());
            state.put("preview_error", e.getMessage());
            return state;
        }
    }

    @Override
    public ActionResult execute(Ctx ctx, Map<String, Object> params, String key) {
        requireShopTarget(params);
        if (!hasObservedFailure(ctx.sessionId())) {
            return ActionResult.fail("No failed shop requests have been observed");
        }
        return ActionResult.ok(ctx.dryRun()
            ? runtime.previewRollback()
            : runtime.rollbackToHealthy());
    }

    @Override
    public boolean reconcile(Ctx ctx, Map<String, Object> params, Map<String, Object> before) {
        return runtime.isAtHealthyTree(before);
    }

    @Override
    public VerifyResult verify(Ctx ctx, Map<String, Object> params) {
        ShopProbeResult result = probes.run(ctx.sessionId(), ShopRequestSource.verification);
        if (result.failures() != 0) {
            return VerifyResult.fail("Fresh verification observed " + result.failures()
                + " failed payment requests out of " + result.requests());
        }
        runtime.markHealthy(result.releaseSha());
        return VerifyResult.pass("Fresh verification passed: 0 failures in "
            + result.requests() + " mock checkouts");
    }

    @Override
    public ActionResult compensate(Ctx ctx, Map<String, Object> params,
                                   Map<String, Object> before, String key) {
        return ActionResult.fail(
            "Git rollback is not automatically compensable; create a separately approved plan");
    }

    private boolean hasObservedFailure(String sessionId) {
        var metrics = telemetry.snapshot(sessionId, runtime.status());
        return metrics.shopperFailures() > 0 || metrics.latestProbeFailures() > 0;
    }

    private static void requireShopTarget(Map<String, Object> params) {
        if (!"payment-service".equals(Params.requireString(params, "service"))) {
            throw new IllegalArgumentException("Only payment-service is connected to the local shop");
        }
        Params.requireEnum(params, "env", "prod");
    }
}
