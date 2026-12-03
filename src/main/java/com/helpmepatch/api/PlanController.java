package com.helpmepatch.api;

import com.helpmepatch.api.dto.PlanRequest;
import com.helpmepatch.api.dto.PlanResponse;
import com.helpmepatch.auth.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PlanController {
    private final PlanService plans;

    public PlanController(PlanService plans) {
        this.plans = plans;
    }

    @PostMapping("/api/plan")
    public PlanResponse plan(@RequestBody(required = false) PlanRequest body) {
        if (body == null || body.prompt() == null || body.prompt().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_PROMPT",
                "Prompt is required.", null);
        }
        if (body.prompt().length() > 1000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROMPT_TOO_LONG",
                "Prompt must be 1000 characters or less.", null);
        }
        return plans.createPlan(body.prompt().trim(), RequestContext.get());
    }
}
