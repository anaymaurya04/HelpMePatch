package com.helpmepatch.engine;

import com.helpmepatch.audit.AuditService;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.sim.DatabaseInitializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StartupSweep {
    private final RunRepository runRepo;
    private final AuditService audit;
    private final DatabaseInitializer databaseInitializer;
    private final boolean enabled;

    public StartupSweep(RunRepository runRepo, AuditService audit,
                        DatabaseInitializer databaseInitializer,
                        @Value("${helpmepatch.startup-sweep.enabled:true}") boolean enabled) {
        this.runRepo = runRepo;
        this.audit = audit;
        this.databaseInitializer = databaseInitializer;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void sweep() {
        if (!enabled || !databaseInitializer.ensureSchema()) {
            return;
        }
        List<Run> running = runRepo.findByStatus(RunStatus.RUNNING);
        for (Run run : running) {
            if (runRepo.transition(run.id(), run.sessionId(), RunStatus.RUNNING, RunStatus.ABORTED)) {
                audit.runFinished(run, RunStatus.ABORTED.name(), "STARTUP_SWEEP");
            }
        }
    }
}
