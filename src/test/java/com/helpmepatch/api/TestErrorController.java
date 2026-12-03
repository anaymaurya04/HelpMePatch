package com.helpmepatch.api;

import com.helpmepatch.domain.Role;
import com.helpmepatch.engine.IllegalStateTransitionException;
import com.helpmepatch.planner.PlanInvalidException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class TestErrorController {
    @GetMapping("/test/forbidden")
    void forbidden() {
        throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
            "Release lead approval required.", Role.release_lead);
    }

    @GetMapping("/test/state")
    void state() {
        throw new IllegalStateTransitionException("wrong state");
    }

    @GetMapping("/test/plan")
    void plan() {
        throw new PlanInvalidException(List.of("bad"));
    }
}
