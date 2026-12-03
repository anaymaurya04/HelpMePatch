package com.helpmepatch.engine;

import com.helpmepatch.domain.Role;

public class UndoForbiddenException extends RuntimeException {
    private final Role requiredRole;

    public UndoForbiddenException(Role requiredRole) {
        super("Undo requires role " + requiredRole.name());
        this.requiredRole = requiredRole;
    }

    public Role requiredRole() {
        return requiredRole;
    }
}
