package com.helpmepatch.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.sim.SeedService;
import com.helpmepatch.test.AdvancingSleeperConfig;
import com.helpmepatch.test.FakeClock;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class,
    AsyncExecutionIT.RecordingPublisherConfig.class})
class AsyncExecutionIT extends PostgresIT {
    @Autowired ExecutionEngine engine;
    @Autowired SeedService seed;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;
    @Autowired FakeClock clock;
    @Autowired RecordingPublisher publisher;

    @BeforeEach
    void fixedClock() {
        clock.set(Instant.parse("2026-12-03T05:00:00Z"));
        publisher.reset();
    }

    @Test
    void execute_returns_before_the_run_finishes_and_publishes_completion() throws Exception {
        String sid = "as-" + UUID.randomUUID();
        seed.seedIfEmpty(sid);
        var run = Fixtures.run(runs, mapper, sid, "run-" + sid);
        Fixtures.step(steps, run, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        engine.executeAsync(sid, run.id());

        assertThat(publisher.awaitCompletion()).isTrue();
        assertThat(publisher.events()).contains("step_update:RUNNING", "step_update:SUCCEEDED",
            "run_complete:SUCCEEDED");
        assertThat(runs.findById(sid, run.id()).orElseThrow().status()).isEqualTo(RunStatus.SUCCEEDED);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RecordingPublisherConfig {
        @Bean
        @Primary
        RecordingPublisher recordingPublisher() {
            return new RecordingPublisher();
        }
    }

    static class RecordingPublisher implements RunEventPublisher {
        private final List<String> events = new CopyOnWriteArrayList<>();
        private volatile CountDownLatch latch = new CountDownLatch(1);

        void reset() {
            events.clear();
            latch = new CountDownLatch(1);
        }

        boolean awaitCompletion() throws InterruptedException {
            return latch.await(5, TimeUnit.SECONDS);
        }

        List<String> events() {
            return events;
        }

        @Override
        public void stepUpdate(String runId, int stepIndex, String status, Object result, String error) {
            events.add("step_update:" + status);
        }

        @Override
        public void uiFlash(String runId, String service, String env, String kind) {
            events.add("ui_flash:" + kind);
        }

        @Override
        public void runComplete(String runId, String status, String outcome) {
            events.add("run_complete:" + status);
            latch.countDown();
        }
    }
}
