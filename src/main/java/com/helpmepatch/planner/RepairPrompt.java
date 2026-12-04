package com.helpmepatch.planner;

import java.util.List;

public final class RepairPrompt {
    private RepairPrompt() {
    }

    public static String build(String intent, PlannerSnapshot snapshot, List<String> errors,
                               String previousJson) {
        StringBuilder sb = new StringBuilder();
        sb.append("Your previous JSON did not validate. Fix every error and return the full plan again.\n");
        if (previousJson != null && !previousJson.isBlank()) {
            sb.append("Previous JSON:\n").append(previousJson).append('\n');
        }
        sb.append("Errors:\n");
        for (String error : errors) {
            sb.append("- ").append(error).append('\n');
        }
        sb.append("Rules are unchanged. Return JSON only.\n\n");
        sb.append("Fleet snapshot (JSON):\n");
        sb.append(snapshot.toPromptJson(new com.fasterxml.jackson.databind.ObjectMapper()));
        sb.append("\n\nOperator intent:\n").append(intent);
        return sb.toString();
    }
}
