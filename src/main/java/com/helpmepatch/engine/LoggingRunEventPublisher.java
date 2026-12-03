package com.helpmepatch.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingRunEventPublisher implements RunEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(LoggingRunEventPublisher.class);

    @Override
    public void stepUpdate(String runId, int stepIndex, String status, Object result, String error) {
        log.info("run {} step {} -> {}{}", runId, stepIndex, status,
            error == null ? "" : " (" + error + ")");
    }

    @Override
    public void uiFlash(String runId, String service, String env, String kind) {
        log.info("run {} flash {}/{} {}", runId, service, env, kind);
    }

    @Override
    public void runComplete(String runId, String status, String outcome) {
        log.info("run {} complete {} {}{}", runId, status,
            outcome == null ? "" : outcome, "");
    }
}
