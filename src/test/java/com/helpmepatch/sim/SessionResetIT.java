package com.helpmepatch.sim;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.audit.AuditContext;
import com.helpmepatch.audit.AuditService;
import com.helpmepatch.audit.HashChain;
import com.helpmepatch.domain.EventType;
import com.helpmepatch.domain.FaultMode;
import com.helpmepatch.engine.ChaosService;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SessionResetIT extends PostgresIT {
    @Autowired SessionService session;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired AuditService audit;
    @Autowired ChaosService chaos;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;

    @Test
    void reset_deletes_runs_and_restarts_the_chain() {
        String sid = "rz-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));
        audit.append(new AuditContext(sid, "demo-engineer", "engineer", "INTENT"),
            EventType.INTENT_RECEIVED, null, null, Map.of("prompt", "scale it"));
        chaos.configure(sid, "deploy", FaultMode.FAIL_BEFORE_APPLY, 2, 0);

        session.reset(sid);

        assertThat(fleet.list(sid)).hasSize(4);
        assertThat(runs.listBySession(sid, 50)).isEmpty();
        var entries = audit.list(sid);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).eventType()).isEqualTo("SIMULATOR_RESET");
        assertThat(entries.get(0).sessionSeq()).isEqualTo(1);
        assertThat(entries.get(0).prevHash()).isEqualTo(HashChain.genesis(sid));
        assertThat(chaos.find(sid, "deploy")).isNull();
    }
}
