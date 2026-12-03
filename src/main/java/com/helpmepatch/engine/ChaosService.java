package com.helpmepatch.engine;

import com.helpmepatch.action.Action;
import com.helpmepatch.action.Ctx;
import com.helpmepatch.action.PartialApplyAction;
import com.helpmepatch.config.Sleeper;
import com.helpmepatch.domain.ChaosConfig;
import com.helpmepatch.domain.FaultMode;
import com.helpmepatch.repo.ChaosRepository;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class ChaosService {
    private final ChaosRepository chaos;
    private final Sleeper sleeper;

    public ChaosService(ChaosRepository chaos, Sleeper sleeper) {
        this.chaos = chaos;
        this.sleeper = sleeper;
    }

    public void configure(String sessionId, String action, FaultMode mode, int count, int delayMs) {
        chaos.upsert(new ChaosConfig(sessionId, action, mode, count, delayMs));
    }

    public void beforeApply(Action action, Ctx ctx, Map<String, Object> params) {
        if (ctx.dryRun()) {
            return;
        }
        ChaosConfig config = active(ctx.sessionId(), action.name());
        if (config == null) {
            return;
        }
        if (config.faultMode() == FaultMode.FAIL_BEFORE_APPLY && chaos.decrement(
            ctx.sessionId(), action.name())) {
            throw new TransientException("chaos: fail before apply");
        }
        if (config.faultMode() == FaultMode.LATENCY_SPIKE && chaos.decrement(
            ctx.sessionId(), action.name())) {
            sleeper.sleep(config.delayMs());
        }
    }

    public void afterApply(Action action, Ctx ctx, Map<String, Object> params) {
        if (ctx.dryRun()) {
            return;
        }
        ChaosConfig config = active(ctx.sessionId(), action.name());
        if (config == null) {
            return;
        }
        if ((config.faultMode() == FaultMode.TIMEOUT_AFTER_APPLY
            || config.faultMode() == FaultMode.PARTIAL_APPLY)
            && chaos.decrement(ctx.sessionId(), action.name())) {
            throw new ApplyTimeoutException("chaos: after apply");
        }
    }

    public boolean isPartial(Action action, Ctx ctx, Map<String, Object> params) {
        ChaosConfig config = active(ctx.sessionId(), action.name());
        return config != null
            && config.faultMode() == FaultMode.PARTIAL_APPLY
            && action instanceof PartialApplyAction;
    }

    public ChaosConfig find(String sessionId, String action) {
        return chaos.find(sessionId, action).orElse(null);
    }

    private ChaosConfig active(String sessionId, String action) {
        return chaos.find(sessionId, action)
            .filter(c -> c.faultMode() != FaultMode.NONE && c.remainingFailures() > 0)
            .orElse(null);
    }
}
