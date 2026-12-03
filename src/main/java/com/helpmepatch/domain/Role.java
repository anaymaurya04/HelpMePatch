package com.helpmepatch.domain;

public enum Role {
    engineer(1, "demo-engineer"),
    release_lead(2, "demo-lead"),
    admin(3, "demo-admin");

    public final int rank;
    public final String actor;

    Role(int rank, String actor) {
        this.rank = rank;
        this.actor = actor;
    }

    public boolean atLeast(Role required) {
        return rank >= required.rank;
    }

    public static Role parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("role is required");
        }
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown role: " + raw);
        }
    }
}
