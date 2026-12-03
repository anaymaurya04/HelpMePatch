package com.helpmepatch.planner;

public class GeminiException extends RuntimeException {
    private final boolean retryable;

    public GeminiException(String message) {
        this(message, false);
    }

    public GeminiException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
