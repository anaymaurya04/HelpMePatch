package com.helpmepatch.audit;

import com.helpmepatch.domain.Run;

public record AuditContext(String sessionId, String actor, String role, String via) {
    public static AuditContext from(Run run) {
        return new AuditContext(run.sessionId(), run.actor(), run.role(), run.via().name());
    }

    public static AuditContext system(String sessionId) {
        return new AuditContext(sessionId, "system", "system", "SYSTEM");
    }
}
