package com.helpmepatch.sim;

import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.ReleaseRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

@Service
public class SimulatorService {
    private static final BigDecimal HEALTHY_TARGET = new BigDecimal("0.0030");
    private static final BigDecimal UNHEALTHY_TARGET = new BigDecimal("0.0600");
    private static final double DECAY_SECONDS = 1.5;

    private final ReleaseRepository releases;

    public SimulatorService(ReleaseRepository releases) {
        this.releases = releases;
    }

    public EffectiveMetrics effective(ServiceState state, Instant now) {
        Release release = releases.find(state.serviceName(), state.currentVersion())
            .orElseThrow(() -> new IllegalStateException(
                "Unknown release " + state.serviceName() + " " + state.currentVersion()));
        return effective(state, release, now);
    }

    public EffectiveMetrics effective(ServiceState state, Release release, Instant now) {
        BigDecimal target = targetFor(release);
        double start = state.errorRate().doubleValue();
        double elapsedSec = Math.max(0,
            Duration.between(state.updatedAt(), now).toMillis()) / 1000.0;
        double base = target.doubleValue()
            + (start - target.doubleValue()) * Math.exp(-elapsedSec / DECAY_SECONDS);

        int h = Objects.hash(state.sessionId(), state.serviceName(), state.env(),
            (int) (now.getEpochSecond() / 5));
        double noise = (Math.floorMod(h, 801) - 400) / 1_000_000.0;
        double effective = Math.max(0.0, Math.min(1.0, base + noise));

        int latency = 45 + (int) Math.round(400 * Math.min(1.0, effective / 0.06))
            + (Math.floorMod(h * 31 + 7, 11) - 5);

        return new EffectiveMetrics(
            BigDecimal.valueOf(effective).setScale(4, RoundingMode.HALF_UP),
            latency,
            target);
    }

    public BigDecimal targetFor(Release release) {
        return release.healthy() ? HEALTHY_TARGET : UNHEALTHY_TARGET;
    }

    public BigDecimal startValue(ServiceState state, Instant now) {
        return effective(state, now).errorRate();
    }
}
