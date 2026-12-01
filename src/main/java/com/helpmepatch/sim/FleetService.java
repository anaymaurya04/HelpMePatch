package com.helpmepatch.sim;

import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.repo.DeployRepository;
import com.helpmepatch.repo.FleetRepository;
import com.helpmepatch.repo.ReleaseRepository;
import com.helpmepatch.web.NotFoundException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class FleetService {
    private final FleetRepository fleet;
    private final ReleaseRepository releases;
    private final DeployRepository deploys;
    private final SimulatorService simulator;

    public FleetService(FleetRepository fleet, ReleaseRepository releases,
                        DeployRepository deploys, SimulatorService simulator) {
        this.fleet = fleet;
        this.releases = releases;
        this.deploys = deploys;
        this.simulator = simulator;
    }

    public List<FleetItem> list(String sessionId) {
        Instant now = Instant.now();
        return fleet.findAll(sessionId).stream().map(state -> item(state, now)).toList();
    }

    public FleetItem get(String sessionId, String service, String env) {
        return item(state(sessionId, service, env), Instant.now());
    }

    public ServiceState state(String sessionId, String service, String env) {
        return fleet.find(sessionId, service, env)
            .orElseThrow(() -> new NotFoundException(
                "Unknown service/env: " + service + "/" + env));
    }

    public Optional<String> lastHealthyVersion(String sessionId, String service, String env) {
        ServiceState state = state(sessionId, service, env);
        return deploys.findLatestHealthyNotCurrent(sessionId, service, env, state.currentVersion())
            .map(d -> d.version());
    }

    public List<FleetSnapshot> snapshot(String sessionId) {
        Instant now = Instant.now();
        return fleet.findAll(sessionId).stream().map(state -> {
            Release release = release(state);
            EffectiveMetrics metrics = simulator.effective(state, release, now);
            List<FleetSnapshot.KnownVersion> known = releases.findByService(state.serviceName())
                .stream()
                .map(r -> new FleetSnapshot.KnownVersion(r.version(), r.healthy()))
                .toList();
            return new FleetSnapshot(
                state.serviceName(), state.env(), state.currentVersion(),
                lastHealthyVersion(sessionId, state.serviceName(), state.env()).orElse(null),
                state.replicas(), state.deployFrozen(), metrics.errorRate(), known);
        }).toList();
    }

    public boolean updateVersion(String sessionId, String service, String env,
                                 String version, BigDecimal startErrorRate, Instant now) {
        return fleet.updateVersion(sessionId, service, env, version, startErrorRate, now);
    }

    public boolean updateReplicas(String sessionId, String service, String env,
                                  int replicas, BigDecimal startErrorRate, Instant now) {
        return fleet.updateReplicas(sessionId, service, env, replicas, startErrorRate, now);
    }

    private FleetItem item(ServiceState state, Instant now) {
        EffectiveMetrics metrics = simulator.effective(state, release(state), now);
        return new FleetItem(
            state.serviceName(), state.env(), state.currentVersion(),
            lastHealthyVersion(state.sessionId(), state.serviceName(), state.env()).orElse(null),
            state.replicas(), state.deployFrozen(), metrics.errorRate(), metrics.latencyMs(),
            state.updatedAt());
    }

    private Release release(ServiceState state) {
        return releases.find(state.serviceName(), state.currentVersion())
            .orElseThrow(() -> new IllegalStateException(
                "Unknown release " + state.serviceName() + " " + state.currentVersion()));
    }
}
