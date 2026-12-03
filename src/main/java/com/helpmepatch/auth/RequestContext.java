package com.helpmepatch.auth;

import com.helpmepatch.domain.Role;

public final class RequestContext {
    public record Values(String sessionId, Role role, String actor) {
    }

    private static final ThreadLocal<Values> HOLDER = new ThreadLocal<>();

    private RequestContext() {
    }

    public static Values get() {
        Values values = HOLDER.get();
        if (values == null) {
            throw new IllegalStateException("no request context");
        }
        return values;
    }

    public static void set(Values values) {
        HOLDER.set(values);
    }

    public static void clear() {
        HOLDER.remove();
    }
}
