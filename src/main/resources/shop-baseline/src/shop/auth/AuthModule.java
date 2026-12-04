package shop.auth;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Demo identity only. Anyone can "log in" with an email; no real credentials exist. */
public final class AuthModule {
    private final Map<String, String> tokens = new ConcurrentHashMap<>();

    public String login(String email) {
        if (email == null || !email.contains("@")) throw new IllegalArgumentException("valid email required");
        String token = UUID.randomUUID().toString();
        tokens.put(token, email);
        return token;
    }

    public String emailFor(String token) {
        return token == null ? null : tokens.get(token);
    }
}
