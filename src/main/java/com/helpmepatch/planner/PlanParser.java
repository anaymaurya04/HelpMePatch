package com.helpmepatch.planner;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.springframework.stereotype.Component;

@Component
public class PlanParser {
    private final ObjectMapper mapper = new ObjectMapper()
        .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);

    public Plan parse(String json) {
        if (json == null || json.isBlank()) {
            throw new PlanInvalidException("empty planner response");
        }
        try {
            Plan plan = mapper.readValue(json, Plan.class);
            if (plan == null) {
                throw new PlanInvalidException("planner response is null");
            }
            return plan;
        } catch (PlanInvalidException e) {
            throw e;
        } catch (Exception e) {
            throw new PlanInvalidException("malformed JSON: " + e.getMessage());
        }
    }
}
