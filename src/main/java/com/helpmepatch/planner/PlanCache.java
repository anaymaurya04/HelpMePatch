package com.helpmepatch.planner;

import com.helpmepatch.audit.HashChain;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class PlanCache {
    private static final int MAX_ENTRIES = 200;

    private record Entry(PlanProposal proposal, Instant expiresAt) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;
    private final long ttlMinutes;

    public PlanCache(Clock clock,
                     @Value("${helpmepatch.planner.cache-ttl-minutes:10}") long ttlMinutes) {
        this.clock = clock;
        this.ttlMinutes = ttlMinutes;
    }

    public PlanProposal get(String intent, String fleetHash) {
        String key = key(intent, fleetHash);
        Entry entry = entries.get(key);
        if (entry == null) {
            return null;
        }
        if (!entry.expiresAt().isAfter(clock.instant())) {
            entries.remove(key);
            return null;
        }
        return entry.proposal();
    }

    public void put(String intent, String fleetHash, PlanProposal proposal) {
        Instant now = clock.instant();
        entries.entrySet().removeIf(e -> !e.getValue().expiresAt().isAfter(now));
        if (entries.size() >= MAX_ENTRIES) {
            entries.entrySet().stream()
                .min(Comparator.comparing(e -> e.getValue().expiresAt()))
                .map(Map.Entry::getKey)
                .ifPresent(entries::remove);
        }
        entries.put(key(intent, fleetHash),
            new Entry(proposal, now.plusSeconds(ttlMinutes * 60)));
    }

    public void clear() {
        entries.clear();
    }

    int size() {
        return entries.size();
    }

    private String key(String intent, String fleetHash) {
        String normalized = intent == null ? "" : intent.trim().replaceAll("\\s+", " ")
            .toLowerCase();
        return HashChain.sha256Hex(normalized + "|" + fleetHash);
    }
}
