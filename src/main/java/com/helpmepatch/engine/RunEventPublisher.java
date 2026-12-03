package com.helpmepatch.engine;

public interface RunEventPublisher {
    void stepUpdate(String runId, int stepIndex, String status, Object result, String error);

    void uiFlash(String runId, String service, String env, String kind);

    void runComplete(String runId, String status, String outcome);
}
