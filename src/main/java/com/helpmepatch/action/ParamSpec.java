package com.helpmepatch.action;

import java.util.Set;

public record ParamSpec(
    String name,
    ParamType type,
    boolean required,
    Integer min,
    Integer max,
    Set<String> allowed
) {
    public static ParamSpec string(String name, boolean required) {
        return new ParamSpec(name, ParamType.STRING, required, null, null, null);
    }

    public static ParamSpec integer(String name, boolean required, int min, int max) {
        return new ParamSpec(name, ParamType.INTEGER, required, min, max, null);
    }

    public static ParamSpec enumOf(String name, boolean required, String... allowed) {
        return new ParamSpec(name, ParamType.ENUM, required, null, null, Set.of(allowed));
    }
}
