package com.helpmepatch.planner;

import java.util.List;

public class PlanInvalidException extends RuntimeException {
    private final List<String> errors;

    public PlanInvalidException(List<String> errors) {
        super("Invalid plan: " + String.join("; ", errors));
        this.errors = List.copyOf(errors);
    }

    public PlanInvalidException(String error) {
        this(List.of(error));
    }

    public List<String> errors() {
        return errors;
    }
}
