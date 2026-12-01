package com.helpmepatch.action;

import java.util.Map;

public interface PartialApplyAction {
    ActionResult executePartial(Ctx ctx, Map<String, Object> params, String key);
}
