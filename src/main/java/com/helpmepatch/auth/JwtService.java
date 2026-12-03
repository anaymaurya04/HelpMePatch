package com.helpmepatch.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.helpmepatch.domain.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

@Service
public class JwtService {
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;
    private final long ttlHours;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();

    public JwtService(@Value("${helpmepatch.jwt.secret}") String secret,
                      @Value("${helpmepatch.jwt.ttl-hours:8}") long ttlHours,
                      Clock clock) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlHours = ttlHours;
        this.clock = clock;
    }

    public String issue(String sessionId, Role role) {
        Instant now = clock.instant();
        ObjectNode header = mapper.createObjectNode();
        header.put("alg", "HS256");
        header.put("typ", "JWT");

        ObjectNode payload = mapper.createObjectNode();
        payload.put("sid", sessionId);
        payload.put("role", role.name());
        payload.put("actor", role.actor);
        payload.put("iat", now.getEpochSecond());
        payload.put("exp", now.plusSeconds(ttlHours * 3600).getEpochSecond());

        String signingInput = encode(header.toString()) + "." + encode(payload.toString());
        return signingInput + "." + sign(signingInput);
    }

    public JwtClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("missing token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new InvalidTokenException("malformed token");
        }
        JsonNode header = readJson(parts[0]);
        if (!"HS256".equals(text(header, "alg")) || !"JWT".equals(text(header, "typ"))) {
            throw new InvalidTokenException("unsupported algorithm");
        }

        String expected = sign(parts[0] + "." + parts[1]);
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = parts[2].getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            throw new InvalidTokenException("bad signature");
        }

        JsonNode payload = readJson(parts[1]);
        long exp = payload.path("exp").asLong(0);
        if (exp <= clock.instant().getEpochSecond()) {
            throw new InvalidTokenException("token expired");
        }
        Role role;
        try {
            role = Role.parse(text(payload, "role"));
        } catch (IllegalArgumentException e) {
            throw new InvalidTokenException("bad role");
        }
        String sid = text(payload, "sid");
        String actor = text(payload, "actor");
        if (sid == null || actor == null) {
            throw new InvalidTokenException("missing claims");
        }
        return new JwtClaims(sid, role, actor,
            Instant.ofEpochSecond(payload.path("iat").asLong(0)),
            Instant.ofEpochSecond(exp));
    }

    private String sign(String signingInput) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return ENCODER.encodeToString(mac.doFinal(
                signingInput.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("cannot sign token", e);
        }
    }

    private String encode(String json) {
        return ENCODER.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode readJson(String part) {
        try {
            return mapper.readTree(DECODER.decode(part));
        } catch (Exception e) {
            throw new InvalidTokenException("malformed token");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
