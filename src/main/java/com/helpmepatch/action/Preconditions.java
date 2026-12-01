package com.helpmepatch.action;

public record Preconditions(boolean ok, String reason) {
    public static Preconditions pass() {
        return new Preconditions(true, null);
    }

    public static Preconditions fail(String reason) {
        return new Preconditions(false, reason);
    }
}
