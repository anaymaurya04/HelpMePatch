package com.helpmepatch.repo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.Via;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RunRepositoryIT extends PostgresIT {
    @Autowired RunRepository runs;
    @Autowired ObjectMapper mapper;

    private Run sample(String runId, String sessionId, String goal) throws Exception {
        return new Run(runId, sessionId, goal, "demo-engineer", "engineer", Via.INTENT, Source.MANUAL,
            RunStatus.PLANNED, null, null, null,
            mapper.readTree("""
              {"explanation":"rollback","steps":[{"action":"rollback","params":{"service":"payment-service","env":"prod","targetVersion":"v1.0.4"}}]}
            """),
            mapper.readTree("[]"), Instant.now(), Instant.now());
    }

    @Test
    void plan_and_params_round_trip_preserve_target_version() throws Exception {
        runs.insert(sample("run-1", "sess-1", "rollback"));
        var loaded = runs.findById("sess-1", "run-1").orElseThrow();
        assertThat(loaded.plan().at("/steps/0/params/targetVersion").asText()).isEqualTo("v1.0.4");
        assertThat(loaded.status()).isEqualTo(RunStatus.PLANNED);
        assertThat(loaded.goal()).isEqualTo("rollback");
    }

    @Test
    void find_is_session_scoped() throws Exception {
        runs.insert(sample("run-2", "sess-2", "g"));
        assertThat(runs.findById("other-session", "run-2")).isEmpty();
    }

    @Test
    void transition_only_moves_from_the_expected_state_in_this_session() throws Exception {
        runs.insert(sample("run-3", "sess-3", "g"));
        assertThat(runs.transition("run-3", "other-session", RunStatus.PLANNED, RunStatus.RUNNING)).isFalse();
        assertThat(runs.transition("run-3", "sess-3", RunStatus.PLANNED, RunStatus.RUNNING)).isTrue();
        assertThat(runs.transition("run-3", "sess-3", RunStatus.PLANNED, RunStatus.RUNNING)).isFalse();
        assertThat(runs.findById("sess-3", "run-3").orElseThrow().status()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    void approve_records_actor_and_role_when_awaiting() throws Exception {
        var run = sample("run-4", "sess-4", "g");
        runs.insert(run);
        runs.transition("run-4", "sess-4", RunStatus.PLANNED, RunStatus.AWAITING_APPROVAL);
        assertThat(runs.approve("run-4", "sess-4", "demo-lead", "release_lead")).isTrue();
        var approved = runs.findById("sess-4", "run-4").orElseThrow();
        assertThat(approved.status()).isEqualTo(RunStatus.APPROVED);
        assertThat(approved.approvedBy()).isEqualTo("demo-lead");
        assertThat(approved.approverRole()).isEqualTo("release_lead");
    }

    @Test
    void list_by_session_is_newest_first_and_limited() throws Exception {
        runs.insert(sample("run-5", "sess-5", "a"));
        runs.insert(sample("run-6", "sess-5", "b"));
        assertThat(runs.listBySession("sess-5", 10)).extracting(Run::id).containsExactly("run-6", "run-5");
        assertThat(runs.listBySession("sess-5", 1)).extracting(Run::id).containsExactly("run-6");
    }
}
