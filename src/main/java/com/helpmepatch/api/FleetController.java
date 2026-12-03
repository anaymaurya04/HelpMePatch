package com.helpmepatch.api;

import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.api.dto.FleetEntryRequest;
import com.helpmepatch.domain.Role;
import com.helpmepatch.sim.FleetItem;
import com.helpmepatch.sim.FleetService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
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

    @GetMapping("/api/fleet/releases")
    public Map<String, Object> releases() {
        return Map.of("items", fleet.releases());
    }

    @PostMapping("/api/fleet")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> add(@RequestBody FleetEntryRequest body) {
        var ctx = RequestContext.get();
        requireAdmin(ctx.role());
        if (body == null || body.service() == null || body.service().isBlank()
            || body.env() == null || body.env().isBlank()
            || body.version() == null || body.version().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FLEET_ENTRY",
                "Service, environment, and release version are required.", null);
        }
        fleet.add(ctx.sessionId(), body.service(), body.env(), body.version(),
            new AuditContext(ctx.sessionId(), ctx.actor(), ctx.role().name(), "FLEET"));
        return Map.of("status", "ADDED");
    }

    @DeleteMapping("/api/fleet/{service}/{env}")
    public Map<String, Object> remove(@PathVariable String service, @PathVariable String env) {
        var ctx = RequestContext.get();
        requireAdmin(ctx.role());
        fleet.remove(ctx.sessionId(), service, env,
            new AuditContext(ctx.sessionId(), ctx.actor(), ctx.role().name(), "FLEET"));
        return Map.of("status", "REMOVED");
    }

    @GetMapping("/api/fleet/{service}/{env}")
    public FleetItem one(@PathVariable String service, @PathVariable String env) {
        return fleet.get(RequestContext.get().sessionId(), service, env);
    }

    private static void requireAdmin(Role role) {
        if (role != Role.admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_REQUIRED",
                "Only the admin demo role can manage fleet entries.", Role.admin);
        }
    }
}
