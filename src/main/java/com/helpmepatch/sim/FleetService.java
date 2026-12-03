package com.helpmepatch.sim;

import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Release;
import com.helpmepatch.domain.ServiceState;
import com.helpmepatch.api.ApiException;
import com.helpmepatch.repo.DeployRepository;
import com.helpmepatch.repo.FleetRepository;
import com.helpmepatch.repo.ReleaseRepository;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.web.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final RunRepository runs;
    private final AuditService audit;

    public FleetService(FleetRepository fleet, ReleaseRepository releases,
                        DeployRepository deploys, SimulatorService simulator,
                        RunRepository runs, AuditService audit) {
        this.fleet = fleet;
        this.releases = releases;
        this.deploys = deploys;
        this.simulator = simulator;
        this.runs = runs;
        this.audit = audit;
    }

    public List<FleetItem> list(String sessionId) {
        Instant now = Instant.now();
        return fleet.findAll(sessionId).stream().map(state -> item(state, now)).toList();
    }

    public List<Release> releases() {
        return releases.findAll();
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

    @Transactional
    public void add(String sessionId, String service, String env, String version,
                    AuditContext context) {
        validateEnvironment(env);
        Release release = releases.find(service, version)
            .orElseThrow(() -> new NotFoundException(
                "Unknown release: " + service + " " + version));
        if (!fleet.insert(sessionId, service, env, version,
            simulator.targetFor(release), Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "FLEET_ENTRY_EXISTS",
                service + "/" + env + " is already in the fleet.", null);
        }
        audit.fleetEntryAdded(context, service, env, version);
    }

    @Transactional
    public void remove(String sessionId, String service, String env, AuditContext context) {
        validateEnvironment(env);
        state(sessionId, service, env);
        if (runs.hasActiveFleetUse(sessionId, service, env)) {
            throw new ApiException(HttpStatus.CONFLICT, "FLEET_ENTRY_IN_USE",
                service + "/" + env + " is referenced by a plan or run that is still active.",
                null);
        }
        if (!fleet.delete(sessionId, service, env)) {
            throw new NotFoundException("Unknown service/env: " + service + "/" + env);
        }
        audit.fleetEntryRemoved(context, service, env);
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

    private static void validateEnvironment(String env) {
        if (!"prod".equals(env) && !"staging".equals(env)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ENVIRONMENT",
                "Environment must be prod or staging.", null);
        }
    }
}
