package com.helpmepatch.sim;

import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.EventType;
import com.helpmepatch.repo.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {
    private final SessionRepository sessions;
    private final SeedService seed;
    private final AuditService audit;

    public SessionService(SessionRepository sessions, SeedService seed, AuditService audit) {
        this.sessions = sessions;
        this.seed = seed;
        this.audit = audit;
    }

    @Transactional
    public void reset(String sessionId) {
        sessions.deleteAll(sessionId);
        seed.seedIfEmpty(sessionId);
        audit.append(new AuditContext(sessionId, "system", "system", "SYSTEM"),
            EventType.SIMULATOR_RESET, null, null,
            java.util.Map.of("reset_at", java.time.Instant.now().toString()));
    }

    public void deleteAll(String sessionId) {
        sessions.deleteAll(sessionId);
    }
}
