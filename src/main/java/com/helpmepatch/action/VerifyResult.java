package com.helpmepatch.action;

public record VerifyResult(boolean passed, String detail) {
    public static VerifyResult pass(String detail) {
        return new VerifyResult(true, detail);
    }

    public static VerifyResult fail(String detail) {
        return new VerifyResult(false, detail);
    }
}
