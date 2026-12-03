package com.helpmepatch.planner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class PromptLibrary {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PromptLibrary() {
    }

    public static String systemPrompt() {
        return """
            You are HelpMePatch, an operations planner. Convert the operator's intent into a JSON plan using only the actions listed in the schema.

            Rules:
            1. Use only actions from the schema. Never invent an action.
            2. Every action's params must use the schema's names exactly. Deploy and rollback need service, env, and targetVersion. Scale needs service, env, and replicas. Reads need service and env. post_status_update needs message and severity; service is optional. page_oncall needs service and message.
            3. env is "prod" or "staging". If the operator does not name an environment, use "prod".
            4. A deploy or rollback targetVersion must be one of the known versions for that service in the fleet snapshot. Never invent a version.
            5. For a rollback, prefer the last healthy version. If the operator names a target, use it only if it is known and healthy.
            6. Guards are optional. A guard is an object with metric (error_rate or latency_ms), op (LT, LTE, GT, GTE), and a number value. Use a guard only when the intent implies a condition (for example, "roll back if the error rate is above 2%").
            7. A non-compensable action (page_oncall) must be the last mutating step. Read steps may follow it.
            8. Do not add fields the schema does not define. Do not include explanations inside steps. No verify field.
            9. If the intent is ambiguous about which service or which target version, set clarification_needed to true, give a short clarification_question, and return an empty steps array. Do not guess.
            10. Maximum 6 steps. Prefer the smallest plan that satisfies the intent.
            11. Never include secrets, shell commands, SQL, or code. Output JSON only.
            """;
    }

    public static JsonNode responseSchema() {
        try {
            return MAPPER.readTree("""
                {
                  "type": "OBJECT",
                  "properties": {
                    "explanation": { "type": "STRING" },
                    "clarification_needed": { "type": "BOOLEAN" },
                    "clarification_question": { "type": "STRING", "nullable": true },
                    "steps": {
                      "type": "ARRAY",
                      "maxItems": 6,
                      "items": {
                        "type": "OBJECT",
                        "properties": {
                          "action": {
                            "type": "STRING",
                            "enum": ["get_status","get_metrics","list_deploys","correlate_changes",
                                     "deploy","rollback","scale","post_status_update","page_oncall"]
                          },
                          "params": {
                            "type": "OBJECT",
                            "properties": {
                              "service": { "type": "STRING" },
                              "env": { "type": "STRING", "enum": ["prod","staging"] },
                              "targetVersion": { "type": "STRING" },
                              "replicas": { "type": "INTEGER" },
                              "message": { "type": "STRING" },
                              "severity": { "type": "STRING", "enum": ["INFO","WARN","CRIT"] }
                            }
                          },
                          "guard": {
                            "type": "OBJECT",
                            "nullable": true,
                            "properties": {
                              "metric": { "type": "STRING", "enum": ["error_rate","latency_ms"] },
                              "op": { "type": "STRING", "enum": ["LT","LTE","GT","GTE"] },
                              "value": { "type": "NUMBER" }
                            },
                            "required": ["metric","op","value"]
                          }
                        },
                        "required": ["action","params"]
                      }
                    }
                  },
                  "required": ["explanation","steps"]
                }
                """);
        } catch (Exception e) {
            throw new IllegalStateException("cannot build Gemini schema", e);
        }
    }

    public static String userPrompt(String intent, PlannerSnapshot snapshot) {
        return "Fleet snapshot (JSON):\n"
            + snapshot.toPromptJson(new ObjectMapper())
            + "\n\nOperator intent:\n"
            + intent;
    }
}
