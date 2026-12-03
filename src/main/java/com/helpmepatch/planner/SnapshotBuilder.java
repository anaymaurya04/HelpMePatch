package com.helpmepatch.planner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.helpmepatch.audit.HashChain;
import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.FleetSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
public class SnapshotBuilder {
    private final FleetService fleet;
    private final ObjectMapper canonical = JsonMapper.builder()
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .build();

    public SnapshotBuilder(FleetService fleet) {
        this.fleet = fleet;
    }

    public PlannerSnapshot build(String sessionId) {
        List<PlannerSnapshot.ServiceSnapshot> services = new ArrayList<>();
        for (FleetSnapshot item : fleet.snapshot(sessionId)) {
            List<PlannerSnapshot.VersionInfo> versions = item.knownVersions().stream()
                .filter(v -> v.version() != null)
                .sorted(Comparator.comparing(FleetSnapshot.KnownVersion::version))
                .map(v -> new PlannerSnapshot.VersionInfo(v.version(), v.healthy()))
                .toList();
            services.add(new PlannerSnapshot.ServiceSnapshot(
                item.service(), item.env(), item.currentVersion(), item.lastHealthyVersion(),
                item.replicas(), item.deployFrozen(),
                item.effectiveErrorRate() == null ? null
                    : item.effectiveErrorRate().setScale(4, RoundingMode.HALF_UP),
                versions));
        }
        services.sort(Comparator.comparing(PlannerSnapshot.ServiceSnapshot::service)
            .thenComparing(PlannerSnapshot.ServiceSnapshot::env));
        return new PlannerSnapshot(List.copyOf(services), hash(services));
    }

    private String hash(List<PlannerSnapshot.ServiceSnapshot> services) {
        ArrayNode stable = canonical.createArrayNode();
        for (PlannerSnapshot.ServiceSnapshot s : services) {
            ObjectNode node = stable.addObject();
            node.put("service", s.service());
            node.put("env", s.env());
            node.put("currentVersion", s.currentVersion());
            if (s.lastHealthyVersion() == null) {
                node.putNull("lastHealthyVersion");
            } else {
                node.put("lastHealthyVersion", s.lastHealthyVersion());
            }
            node.put("replicas", s.replicas());
            node.put("deployFrozen", s.deployFrozen());
            ArrayNode known = node.putArray("knownVersions");
            for (PlannerSnapshot.VersionInfo v : s.knownVersions()) {
                ObjectNode kv = known.addObject();
                kv.put("version", v.version());
                kv.put("healthy", v.healthy());
            }
        }
        try {
            return HashChain.sha256Hex(canonical.writeValueAsString(stable));
        } catch (Exception e) {
            throw new IllegalStateException("cannot hash planner snapshot", e);
        }
    }
}
