package com.helpmepatch.audit;

public record AuditVerifyResult(boolean valid, Integer brokenSeq) {
}
