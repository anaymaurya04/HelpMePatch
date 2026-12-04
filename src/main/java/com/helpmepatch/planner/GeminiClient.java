package com.helpmepatch.planner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.config.Sleeper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

@Component
public class GeminiClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(GeminiClient.class);

    private final RestClient client;
    private final Sleeper sleeper;
    private final String model;
    private final ObjectMapper mapper = new ObjectMapper();

    public GeminiClient(RestClient.Builder builder, Sleeper sleeper,
                        @Value("${helpmepatch.gemini.api-key:}") String apiKey,
                        @Value("${helpmepatch.gemini.model:gemini-3.5-flash-lite}") String model) {
        this.sleeper = sleeper;
        this.model = model;
        this.client = builder
            .baseUrl("https://generativelanguage.googleapis.com")
            .defaultHeader("x-goog-api-key", apiKey)
            .build();
    }

    public String generate(String system, String user, JsonNode schema) {
        Map<String, Object> body = Map.of(
            "systemInstruction", Map.of("parts", List.of(Map.of("text", system))),
            "contents", List.of(Map.of("role", "user",
                "parts", List.of(Map.of("text", user)))),
            "generationConfig", Map.of(
                "temperature", 0,
                "responseMimeType", "application/json",
                "responseSchema", schema,
                "maxOutputTokens", 1024));

        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String raw = client.post()
                    .uri("/v1beta/models/{model}:generateContent", model)
                    .body(body)
                    .retrieve()
                    .body(String.class);
                LOGGER.debug("Gemini raw response: {}", raw);
                return parse(raw);
            } catch (RestClientResponseException e) {
                boolean retryable = e.getStatusCode().value() == 429
                    || e.getStatusCode().is5xxServerError();
                if (retryable && attempt == 0) {
                    sleeper.sleep(500);
                    continue;
                }
                throw new GeminiException("Gemini returned " + e.getStatusCode().value(),
                    retryable);
            } catch (GeminiException e) {
                if (e.retryable() && attempt == 0) {
                    sleeper.sleep(500);
                    continue;
                }
                throw e;
            } catch (Exception e) {
                if (attempt == 0) {
                    sleeper.sleep(500);
                    continue;
                }
                throw new GeminiException(
                    "Gemini call failed (" + e.getClass().getSimpleName() + ")", true);
            }
        }
        throw new GeminiException("Gemini call failed", true);
    }

    private String parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new GeminiException("empty Gemini response");
        }
        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode feedback = root.path("promptFeedback");
            if (feedback.hasNonNull("blockReason")) {
                throw new GeminiException("blocked: " + feedback.get("blockReason").asText());
            }
            JsonNode text = root.path("candidates").path(0).path("content").path("parts")
                .path(0).path("text");
            if (text.isMissingNode() || text.asText().isBlank()) {
                throw new GeminiException("empty candidate");
            }
            return text.asText();
        } catch (GeminiException e) {
            throw e;
        } catch (Exception e) {
            throw new GeminiException("malformed Gemini response", false);
        }
    }
}
