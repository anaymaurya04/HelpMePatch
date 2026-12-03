package com.helpmepatch.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpmepatch.domain.Run;
import com.helpmepatch.domain.RunStatus;
import com.helpmepatch.domain.RunStep;
import com.helpmepatch.domain.Source;
import com.helpmepatch.domain.StepStatus;
import com.helpmepatch.domain.Via;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.repo.RunStepRepository;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class Fixtures {
    private Fixtures() {
    }

    public static Run run(RunRepository runs, ObjectMapper mapper,
                          String sessionId, String runId, RunStatus status) {
        Run run = new Run(runId, sessionId, "goal", "demo-engineer", "engineer",
            Via.INTENT, Source.FALLBACK, status, null, null, null,
            mapper.createObjectNode(), mapper.createObjectNode(),
            Instant.now(), Instant.now());
        runs.insert(run);
        return run;
    }

    public static Run run(RunRepository runs, ObjectMapper mapper,
                          String sessionId, String runId) {
        return run(runs, mapper, sessionId, runId, RunStatus.PLANNED);
    }

    public static RunStep step(RunStepRepository steps, Run run, int index,
                               String action, Map<String, Object> params,
                               Map<String, Object> guard) {
        RunStep step = new RunStep("step-" + run.id() + "-" + index, run.sessionId(), run.id(),
            index, action, params, guard, "ALLOW", StepStatus.PENDING,
            run.id() + ":" + index, null, null, null, null, 0);
        steps.insertAll(List.of(step));
        return step;
    }

    public static RunStep step(RunStepRepository steps, Run run, int index,
                               String action, Map<String, Object> params) {
        return step(steps, run, index, action, params, null);
    }
}
