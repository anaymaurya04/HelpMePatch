package com.helpmepatch.auth;

import com.helpmepatch.domain.Role;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.sim.SessionService;
import org.springframework.http.HttpStatus;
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
    private final SessionService sessions;

    public AuthController(JwtService jwt, SeedService seed, SessionService sessions) {
        this.jwt = jwt;
        this.seed = seed;
        this.sessions = sessions;
    }

    @PostMapping("/api/auth/switch-role")
    public SwitchRoleResponse switchRole(
        @RequestBody(required = false) SwitchRoleRequest body,
        @RequestHeader(value = "Authorization", required = false) String auth) {
        Role role;
        try {
            role = Role.parse(body == null ? null : body.role());
        } catch (IllegalArgumentException e) {
            throw new com.helpmepatch.api.ApiException(
                HttpStatus.BAD_REQUEST, "INVALID_ROLE", e.getMessage(), null);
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

    @PostMapping("/api/session/reset")
    public java.util.Map<String, Object> reset(
        @RequestHeader(value = "Authorization", required = false) String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) {
            throw new org.springframework.web.server.ResponseStatusException(
                HttpStatus.UNAUTHORIZED, "Missing token");
        }
        try {
            var claims = jwt.verify(auth.substring(7));
            sessions.reset(claims.sessionId());
            return java.util.Map.of("status", "RESET", "session_id", claims.sessionId());
        } catch (InvalidTokenException e) {
            throw new com.helpmepatch.api.ApiException(
                HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Invalid or expired token", null);
        }
    }
}
