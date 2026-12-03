package com.helpmepatch.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class HashChain {
    private HashChain() {
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String genesis(String sessionId) {
        return sha256Hex("HELPMEPATCH:" + sessionId);
    }

    public static String entryHash(String prevHash, String sessionId, int seq,
                                   String runId, String stepId, String actor, String role,
                                   String via, String eventType, String payloadText) {
        String input = String.join("|",
            prevHash, sessionId, Integer.toString(seq),
            nvl(runId), nvl(stepId), actor, role, via, eventType, payloadText);
        return sha256Hex(input);
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}
