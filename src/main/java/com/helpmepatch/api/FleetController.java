package com.helpmepatch.api;

import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.sim.FleetItem;
import com.helpmepatch.sim.FleetService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class FleetController {
    private final FleetService fleet;

    public FleetController(FleetService fleet) {
        this.fleet = fleet;
    }

    @GetMapping("/api/fleet")
    public Map<String, Object> list() {
        var ctx = RequestContext.get();
        return Map.of("items", fleet.list(ctx.sessionId()));
    }

    @GetMapping("/api/fleet/{service}/{env}")
    public FleetItem one(@PathVariable String service, @PathVariable String env) {
        return fleet.get(RequestContext.get().sessionId(), service, env);
    }
}
