package com.helpmepatch.engine;

import com.helpmepatch.action.ActionResult;
import com.helpmepatch.domain.StepStatus;

public record StepOutcome(StepStatus status, ActionResult result, String error, int attempts) {
}
