package com.helpmepatch.planner;

import com.helpmepatch.shop.ShopMetrics;
import com.helpmepatch.shop.ShopRuntimeManager;
import com.helpmepatch.shop.ShopTelemetryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

@Component
public class ShopIntentPlanner {
    private final ShopRuntimeManager runtime;
    private final ShopTelemetryService telemetry;
    private final PlanValidator validator;

    public ShopIntentPlanner(ShopRuntimeManager runtime, ShopTelemetryService telemetry,
                             PlanValidator validator) {
        this.runtime = runtime;
        this.telemetry = telemetry;
        this.validator = validator;
    }

    public PlanProposal planIfApplicable(String intent, String sessionId) {
        if (!runtime.enabled() || !isShopIntent(intent)) {
            return null;
        }
        ShopMetrics metrics = telemetry.snapshot(sessionId, runtime.status());
        boolean failedRequests = metrics.shopperFailures() > 0
            || metrics.latestProbeFailures() > 0;
        boolean wantsRecovery = wantsRecovery(intent);
        List<PlanStep> steps = new ArrayList<>();
        steps.add(step("get_shop_metrics"));
        if (wantsRecovery && failedRequests) {
            steps.add(step("rollback_shop"));
        }
        String explanation;
        if (wantsRecovery && failedRequests) {
            long failures = metrics.latestProbeRequests() > 0
                ? metrics.latestProbeFailures() : metrics.shopperFailures();
            long requests = metrics.latestProbeRequests() > 0
                ? metrics.latestProbeRequests() : metrics.shopperRequests();
            explanation = "Observed " + failures + " failed payment requests out of " + requests
                + " on release " + shortSha(metrics.releaseSha())
                + ". Roll back to the last verified healthy shop release and run a fresh "
                + "100-check verification.";
        } else if (failedRequests) {
            explanation = "Read the actual shop request outcomes and active release. "
                + "No code or runtime state will change.";
        } else {
            explanation = "No failed payment requests are recorded yet. Read the current "
                + "shop evidence first; run the fixed 100-check probe in the shop to collect "
                + "a measurable sample before requesting recovery.";
        }
        Plan plan = new Plan(explanation, steps, false, null);
        Plan checked = validator.validate(plan, sessionId);
        return new PlanProposal("FALLBACK", checked, checked.explanation(), false, null);
    }

    private static PlanStep step(String action) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("service", "payment-service");
        params.put("env", "prod");
        return new PlanStep(action, params);
    }

    private static boolean isShopIntent(String intent) {
        String value = intent.toLowerCase(Locale.ROOT);
        // Only intercept requests that clearly refer to the local mock shop. Matching on
        // "payment" plus any incident word hijacked ordinary fleet requests such as
        // "roll back payment-service in prod" before Gemini ever saw them.
        return java.util.regex.Pattern.compile("\\b(shop|storefront|checkout)\\b")
            .matcher(value).find()
            || value.contains("mock order");
    }

    private static boolean wantsRecovery(String intent) {
        String value = intent.toLowerCase(Locale.ROOT);
        return value.contains("rollback") || value.contains("roll back")
            || value.contains("recover") || value.contains("restore")
            || value.contains("fix") || value.contains("remediate");
    }

    private static String shortSha(String sha) {
        return sha == null ? "unknown release" : sha.substring(0, Math.min(12, sha.length()));
    }
}
