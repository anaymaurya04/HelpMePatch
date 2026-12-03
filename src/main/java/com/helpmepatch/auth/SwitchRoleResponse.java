package com.helpmepatch.auth;

public record SwitchRoleResponse(String token, String sessionId, String role) {
}
