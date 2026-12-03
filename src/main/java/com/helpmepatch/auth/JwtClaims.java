package com.helpmepatch.auth;

import com.helpmepatch.domain.Role;

import java.time.Instant;

public record JwtClaims(String sessionId, Role role, String actor,
                        Instant issuedAt, Instant expiresAt) {
}
