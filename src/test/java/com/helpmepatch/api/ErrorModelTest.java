package com.helpmepatch.api;

import com.helpmepatch.auth.JwtService;
import com.helpmepatch.engine.IllegalStateTransitionException;
import com.helpmepatch.planner.PlanInvalidException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TestErrorController.class)
@Import(ApiExceptionHandler.class)
class ErrorModelTest {
    @Autowired MockMvc mvc;

    @MockBean JwtService jwtService;

    @Test
    void api_exception_maps_status_and_body() throws Exception {
        mvc.perform(get("/test/forbidden"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error").value("FORBIDDEN"))
            .andExpect(jsonPath("$.message").value("Release lead approval required."))
            .andExpect(jsonPath("$.required_role").value("release_lead"));
    }

    @Test
    void transition_maps_to_conflict() throws Exception {
        mvc.perform(get("/test/state"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("WRONG_STATE"));
    }

    @Test
    void plan_invalid_maps_to_422() throws Exception {
        mvc.perform(get("/test/plan"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.error").value("PLAN_INVALID"));
    }
}
