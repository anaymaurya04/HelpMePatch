package com.helpmepatch.domain;

public enum RunStatus {
    NEW,
    DENIED,
    PLANNED,
    AWAITING_APPROVAL,
    APPROVED,
    CANCELLED,
    RUNNING,
    SUCCEEDED,
    COMPENSATING,
    ROLLED_BACK,
    COMPENSATION_FAILED,
    ABORTED
}
