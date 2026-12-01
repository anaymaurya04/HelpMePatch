package com.helpmepatch.domain;

public enum FaultMode {
    NONE, FAIL_BEFORE_APPLY, TIMEOUT_AFTER_APPLY, PARTIAL_APPLY, LATENCY_SPIKE
}
