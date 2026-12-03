package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.Via;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RunTransitionIT extends PostgresIT {
    @Autowired RunRepository runs;
    @Autowired ObjectMapper mapper;

    @Test
    void transition_is_conditional() {
        var plan = mapper.createObjectNode();
        var verdicts = mapper.createObjectNode();
        var run = new Run("tr-" + java.util.UUID.randomUUID(), "tr1", "goal", "demo-engineer",
            "engineer", Via.INTENT, Source.FALLBACK, RunStatus.PLANNED, null, null, null,
            plan, verdicts, Instant.now(), Instant.now());
        runs.insert(run);

        assertThat(runs.transition(run.id(), "tr1", RunStatus.PLANNED, RunStatus.RUNNING))
            .isTrue();
        assertThat(runs.transition(run.id(), "tr1", RunStatus.PLANNED, RunStatus.RUNNING))
            .isFalse();
        assertThat(runs.findById("tr1", run.id()).orElseThrow().status())
            .isEqualTo(RunStatus.RUNNING);
    }
}
