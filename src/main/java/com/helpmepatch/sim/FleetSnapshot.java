package com.helpmepatch.sim;

import java.math.BigDecimal;
import java.util.List;

public record FleetSnapshot(
    String service, String env, String currentVersion, String lastHealthyVersion,
    int replicas, boolean deployFrozen, BigDecimal effectiveErrorRate,
    List<KnownVersion> knownVersions) {

    public record KnownVersion(String version, boolean healthy) {
    }
}
