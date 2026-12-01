package com.helpmepatch.action;

import java.util.Map;

public record ActionResult(boolean ok, Map<String, Object> data, String message) {
    public static ActionResult ok(Map<String, Object> data) {
        return new ActionResult(true, data, null);
    }

    public static ActionResult fail(String message) {
        return new ActionResult(false, Map.of(), message);
    }
}
