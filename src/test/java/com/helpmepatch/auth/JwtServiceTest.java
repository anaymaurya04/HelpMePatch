package com.helpmepatch.auth;

import com.helpmepatch.domain.Role;
import com.helpmepatch.test.FakeClock;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {
    private static final String SECRET = "test-secret-0123456789abcdef0123456789abcdef";
    private static final Instant T0 = Instant.parse("2026-12-03T00:00:00Z");

    private final FakeClock clock = new FakeClock(T0);
    private final JwtService jwt = new JwtService(SECRET, 8, clock);

    @Test
    void issues_and_verifies_a_token() {
        var token = jwt.issue("s1", Role.engineer);
        var claims = jwt.verify(token);

        assertThat(claims.sessionId()).isEqualTo("s1");
        assertThat(claims.role()).isEqualTo(Role.engineer);
        assertThat(claims.actor()).isEqualTo("demo-engineer");
        assertThat(claims.expiresAt()).isEqualTo(T0.plusSeconds(8 * 3600));
    }

    @Test
    void rejects_a_tampered_signature() {
        String token = jwt.issue("s1", Role.engineer);
        String tampered = token.substring(0, token.length() - 1)
            + (token.endsWith("A") ? "B" : "A");

        assertThatThrownBy(() -> jwt.verify(tampered))
            .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejects_a_tampered_payload() {
        String token = jwt.issue("s1", Role.engineer);
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]));
        String changed = payload.replace("\"engineer\"", "\"admin\"");
        String forged = parts[0] + "."
            + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(changed.getBytes())
            + "." + parts[2];

        assertThatThrownBy(() -> jwt.verify(forged))
            .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejects_an_expired_token() {
        String token = jwt.issue("s1", Role.engineer);
        clock.advanceMillis(9 * 3600 * 1000L);

        assertThatThrownBy(() -> jwt.verify(token))
            .isInstanceOf(InvalidTokenException.class)
            .hasMessageContaining("expired");
    }

    @Test
    void rejects_the_none_algorithm() {
        String token = jwt.issue("s1", Role.engineer);
        String[] parts = token.split("\\.");
        String header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes());
        assertThatThrownBy(() -> jwt.verify(header + "." + parts[1] + "." + parts[2]))
            .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void rejects_a_short_secret_at_construction() {
        assertThatThrownBy(() -> new JwtService("short", 8, clock))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("32");
    }

    @Test
    void rejects_garbage() {
        assertThatThrownBy(() -> jwt.verify("not-a-token"))
            .isInstanceOf(InvalidTokenException.class);
    }
}
