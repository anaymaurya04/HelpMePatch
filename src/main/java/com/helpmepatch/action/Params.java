package com.helpmepatch.action;

import java.util.Map;

public final class Params {
    private Params() {
    }

    public static String requireString(Map<String, Object> params, String name) {
        Object value = params.get(name);
        if (!(value instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        return s;
    }

    public static String optionalString(Map<String, Object> params, String name) {
        Object value = params.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException("Invalid parameter: " + name);
        }
        return s;
    }

    public static int requireInt(Map<String, Object> params, String name) {
        Object value = params.get(name);
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid integer parameter: " + name);
            }
        }
        throw new IllegalArgumentException("Missing required parameter: " + name);
    }

    public static String requireEnum(Map<String, Object> params, String name, String... allowed) {
        String value = requireString(params, name);
        for (String candidate : allowed) {
            if (candidate.equals(value)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Invalid value for " + name + ": " + value);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object value, String name) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalArgumentException("Parameter must be an object: " + name);
    }
}
