package com.helpmepatch.auth;

import com.helpmepatch.domain.Role;
import com.helpmepatch.sim.SeedService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
public class AuthController {
    private final JwtService jwt;
    private final SeedService seed;

    public AuthController(JwtService jwt, SeedService seed) {
        this.jwt = jwt;
        this.seed = seed;
    }

    @PostMapping("/api/auth/switch-role")
    public SwitchRoleResponse switchRole(
        @RequestBody(required = false) SwitchRoleRequest body,
        @RequestHeader(value = "Authorization", required = false) String auth) {
        Role role;
        try {
            role = Role.parse(body == null ? null : body.role());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }

        String sessionId = null;
        if (auth != null && auth.startsWith("Bearer ")) {
            try {
                sessionId = jwt.verify(auth.substring(7)).sessionId();
            } catch (InvalidTokenException ignored) {
                // An invalid token starts a fresh demo sandbox.
            }
        }
        if (sessionId == null) {
            sessionId = UUID.randomUUID().toString();
        }
        seed.seedIfEmpty(sessionId);
        return new SwitchRoleResponse(jwt.issue(sessionId, role), sessionId, role.name());
    }
}
