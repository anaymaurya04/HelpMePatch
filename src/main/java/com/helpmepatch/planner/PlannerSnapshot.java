package com.helpmepatch.planner;

import java.math.BigDecimal;
import java.util.List;

public record PlannerSnapshot(
    List<ServiceSnapshot> services,
    String hash
) {
    public record ServiceSnapshot(
        String service, String env, String currentVersion, String lastHealthyVersion,
        int replicas, boolean deployFrozen, BigDecimal errorRate,
        List<VersionInfo> knownVersions) {
    }

    public record VersionInfo(String version, boolean healthy) {
    }

    public String toPromptJson(com.fasterxml.jackson.databind.ObjectMapper mapper) {
        try {
            return mapper.writeValueAsString(java.util.Map.of("services", services));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize planner snapshot", e);
        }
    }
}
