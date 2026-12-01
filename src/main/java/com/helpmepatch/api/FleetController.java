package com.helpmepatch.api;

import com.helpmepatch.sim.FleetService;
import com.helpmepatch.sim.SeedService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Thin Day 1 smoke endpoint. The authenticated fleet API lands with the API module.
 */
@RestController
public class FleetController {
    private final FleetService fleet;
    private final SeedService seed;

    public FleetController(FleetService fleet, SeedService seed) {
        this.fleet = fleet;
        this.seed = seed;
    }

    @GetMapping("/api/fleet")
    public Map<String, Object> list(
        @RequestHeader(value = "X-Session-Id", defaultValue = "demo") String sessionId) {
        seed.seedIfEmpty(sessionId);
        return Map.of("items", fleet.list(sessionId));
    }
}
