package com.helpmepatch.sim;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.audit.AuditVerifier;
import com.helpmepatch.engine.ExecutionEngine;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;
import com.helpmepatch.test.AdvancingSleeperConfig;
import com.helpmepatch.test.FakeClockConfig;
import com.helpmepatch.test.Fixtures;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Import({FakeClockConfig.class, AdvancingSleeperConfig.class})
class SessionIsolationIT extends PostgresIT {
    @Autowired ExecutionEngine engine;
    @Autowired SeedService seed;
    @Autowired FleetService fleet;
    @Autowired AuditVerifier verifier;
    @Autowired RunRepository runs;
    @Autowired RunStepRepository steps;
    @Autowired ObjectMapper mapper;

    @Test
    void two_sessions_mutating_concurrently_do_not_touch_each_other() throws Exception {
        String a = "iso-a-" + UUID.randomUUID();
        String b = "iso-b-" + UUID.randomUUID();
        seed.seedIfEmpty(a);
        seed.seedIfEmpty(b);

        var runA = Fixtures.run(runs, mapper, a, "run-" + a);
        Fixtures.step(steps, runA, 0, "deploy",
            Map.of("service", "payment-service", "env", "prod", "targetVersion", "v2.1.0"));
        var runB = Fixtures.run(runs, mapper, b, "run-" + b);
        Fixtures.step(steps, runB, 0, "scale",
            Map.of("service", "order-service", "env", "prod", "replicas", 5));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        for (var pair : java.util.List.of(Map.entry(a, runA.id()), Map.entry(b, runB.id()))) {
            pool.submit(() -> {
                try {
                    start.await();
                    engine.execute(pair.getKey(), pair.getValue());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(fleet.get(a, "payment-service", "prod").currentVersion()).isEqualTo("v2.1.0");
        assertThat(fleet.get(b, "payment-service", "prod").currentVersion()).isEqualTo("v1.0.5");
        assertThat(fleet.get(b, "order-service", "prod").replicas()).isEqualTo(5);
        assertThat(verifier.verify(a).valid()).isTrue();
        assertThat(verifier.verify(b).valid()).isTrue();
    }
}
