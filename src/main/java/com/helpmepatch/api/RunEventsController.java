package com.helpmepatch.api;

import com.helpmepatch.auth.RequestContext;
import com.helpmepatch.repo.RunRepository;
import com.helpmepatch.web.NotFoundException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;

@RestController
public class RunEventsController {
    private final RunRepository runRepo;

    public RunEventsController(RunRepository runRepo) {
        this.runRepo = runRepo;
    }

    @GetMapping(value = "/api/runs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String id) {
        var ctx = RequestContext.get();
        runRepo.findById(ctx.sessionId(), id)
            .orElseThrow(() -> new NotFoundException("run not found"));

        SseEmitter emitter = new SseEmitter(0L);
        try {
            emitter.send(SseEmitter.event().name("open").data(Map.of("run_id", id)));
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
        return emitter;
    }
}
