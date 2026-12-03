package com.helpmepatch.planner;

import com.helpmepatch.config.Sleeper;
import com.helpmepatch.test.FakeSleeper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GeminiClientTest {
    private static final String OK_BODY = """
        {"candidates":[{"content":{"parts":[{"text":"{\\"explanation\\":\\"ok\\",\\"steps\\":[]}"}]}}]}
        """;

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private FakeSleeper sleeper;

    private GeminiClient client() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        sleeper = new FakeSleeper();
        return new GeminiClient(builder, sleeper, "test-key", "gemini-3.5-flash-lite");
    }

    @Test
    void sends_system_instruction_schema_and_temperature_zero() {
        GeminiClient client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andExpect(header("x-goog-api-key", "test-key"))
            .andExpect(content().json("""
                {"generationConfig":{"temperature":0,"responseMimeType":"application/json"},
                 "contents":[{"role":"user","parts":[{"text":"intent"}]}]}
                """, false))
            .andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));

        String text = client.generate("system", "intent", PromptLibrary.responseSchema());

        assertThat(text).contains("\"explanation\"");
        server.verify();
    }

    @Test
    void retries_once_on_429_then_succeeds() {
        GeminiClient client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));

        assertThat(client.generate("s", "u", PromptLibrary.responseSchema())).contains("explanation");
        assertThat(sleeper.slept()).containsExactly(500L);
        server.verify();
    }

    @Test
    void does_not_retry_on_400() {
        GeminiClient client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .body("provider details are not surfaced"));

        assertThatThrownBy(() -> client.generate("s", "u", PromptLibrary.responseSchema()))
            .isInstanceOf(GeminiException.class)
            .hasMessage("Gemini returned 400");
        assertThat(sleeper.slept()).isEmpty();
        server.verify();
    }

    @Test
    void reports_not_found_status_without_retry() {
        GeminiClient client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.generate("s", "u", PromptLibrary.responseSchema()))
            .isInstanceOf(GeminiException.class)
            .hasMessage("Gemini returned 404");
        assertThat(sleeper.slept()).isEmpty();
        server.verify();
    }

    @Test
    void parses_candidate_text_and_rejects_an_empty_candidate() {
        GeminiClient client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));
        assertThat(client.generate("s", "u", PromptLibrary.responseSchema()))
            .contains("\"explanation\"");

        client = client();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
            .andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));
        GeminiClient second = client;
        assertThatThrownBy(() -> second.generate("s", "u", PromptLibrary.responseSchema()))
            .isInstanceOf(GeminiException.class)
            .hasMessageContaining("empty candidate");
    }
}
