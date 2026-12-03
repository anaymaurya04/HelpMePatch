package com.helpmepatch.planner;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PlannerProperties {
    private final boolean enabled;
    private final boolean forceFallback;
    private final String apiKey;
    private final String model;

    public PlannerProperties(
        @Value("${helpmepatch.gemini.enabled:true}") boolean enabled,
        @Value("${helpmepatch.planner.force-fallback:false}") boolean forceFallback,
        @Value("${helpmepatch.gemini.api-key:}") String apiKey,
        @Value("${helpmepatch.gemini.model:gemini-3.5-flash-lite}") String model) {
        this.enabled = enabled;
        this.forceFallback = forceFallback;
        this.apiKey = apiKey;
        this.model = model;
    }

    public boolean geminiActive() {
        return enabled && !forceFallback && apiKey != null && !apiKey.isBlank();
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean forceFallback() {
        return forceFallback;
    }

    public String model() {
        return model;
    }
}
