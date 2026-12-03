package com.helpmepatch.audit;

import com.helpmepatch.domain.EventType;
import com.helpmepatch.test.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class AuditAppendIT extends PostgresIT {
    @Autowired AuditService audit;
    @Autowired AuditVerifier verifier;

    private String sid() {
        return "au-" + UUID.randomUUID();
    }

    @Test
    void first_entry_starts_at_seq_one_with_genesis_prev() {
        String sid = sid();
        var ctx = new AuditContext(sid, "demo-engineer", "engineer", "INTENT");
        var entry = audit.append(ctx, EventType.INTENT_RECEIVED, null, null,
            Map.of("prompt", "why"));

        assertThat(entry.sessionSeq()).isEqualTo(1);
        assertThat(entry.prevHash()).isEqualTo(HashChain.genesis(sid));
        assertThat(entry.entryHash()).hasSize(64);
        assertThat(verifier.verify(sid).valid()).isTrue();
    }

    @Test
    void sequence_is_contiguous_and_links_prev_hash() {
        String sid = sid();
        var ctx = new AuditContext(sid, "demo-engineer", "engineer", "INTENT");
        var first = audit.append(ctx, EventType.INTENT_RECEIVED, null, null, Map.of("n", 1));
        var second = audit.append(ctx, EventType.PLAN_GENERATED, "r1", null, Map.of("n", 2));

        assertThat(second.sessionSeq()).isEqualTo(2);
        assertThat(second.prevHash()).isEqualTo(first.entryHash());
        assertThat(verifier.verify(sid).valid()).isTrue();
    }

    @Test
    void concurrent_appends_are_serialized() throws Exception {
        String sid = sid();
        var ctx = new AuditContext(sid, "demo-engineer", "engineer", "INTENT");
        int count = 20;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(count);
        for (int i = 0; i < count; i++) {
            final int n = i;
            pool.submit(() -> {
                try {
                    start.await();
                    audit.append(ctx, EventType.INTENT_RECEIVED, null, null, Map.of("n", n));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        List<Integer> seqs = audit.list(sid).stream().map(e -> e.sessionSeq()).toList();
        assertThat(seqs).containsExactlyElementsOf(
            IntStream.rangeClosed(1, count).boxed().toList());
        assertThat(verifier.verify(sid).valid()).isTrue();
    }

    @Test
    void different_sessions_have_independent_chains() {
        var a = new AuditContext(sid(), "demo-engineer", "engineer", "INTENT");
        var b = new AuditContext(sid(), "demo-lead", "release_lead", "INTENT");
        var ea = audit.append(a, EventType.INTENT_RECEIVED, null, null, Map.of("n", 1));
        var eb = audit.append(b, EventType.INTENT_RECEIVED, null, null, Map.of("n", 1));

        assertThat(ea.sessionSeq()).isEqualTo(1);
        assertThat(eb.sessionSeq()).isEqualTo(1);
        assertThat(verifier.verify(a.sessionId()).valid()).isTrue();
        assertThat(verifier.verify(b.sessionId()).valid()).isTrue();
    }
}
