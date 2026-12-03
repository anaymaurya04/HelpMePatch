package com.helpmepatch.api;

import com.helpmepatch.domain.Role;
import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Role requiredRole;

    public ApiException(HttpStatus status, String code, String message, Role requiredRole) {
        super(message);
        this.status = status;
        this.code = code;
        this.requiredRole = requiredRole;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Role requiredRole() {
        return requiredRole;
    }
}
