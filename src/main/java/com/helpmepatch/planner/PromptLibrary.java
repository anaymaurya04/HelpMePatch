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
            3. Use "prod" or "staging" exactly as the operator states. A version described as already running in an environment is context, not a request to deploy there. Do not infer a deployment destination.
            4. A deploy or rollback targetVersion must match a known version for that service in the fleet snapshot. Match versions with or without a leading "v"; never invent a version.
            5. For a rollback, prefer the last healthy version. If the operator names a target, use it only if it is known and healthy.
            6. Guards are optional. A guard is an object with metric (error_rate or latency_ms), op (LT, LTE, GT, GTE), and a number value. Use a guard only when the intent implies a condition (for example, "roll back if the error rate is above 2%"). For error_rate, values are fractions (2% is 0.02); latency_ms values are milliseconds.
            7. A non-compensable action (page_oncall) must be the last mutating step. Read steps may follow it.
            8. Do not add fields the schema does not define. Do not include explanations inside steps. No verify field.
            9. If the operator asks to check prerequisites, assess readiness, or build a safe implementation plan for a named release without explicitly asking to change it, make a read-only plan using correlate_changes, get_status, get_metrics, and list_deploys. Use the stated service, environment, and version; do not ask for information already stated.
            10. For an explicit promotion from one environment to another, use the source environment for read-only prerequisite checks and the stated destination for deploy. If the destination is stated, never ask which environment to promote to.
            11. If the operator explicitly asks to deploy or promote but does not state the destination environment, ask only for that missing destination. Do not ask again for a service, environment, or version already stated.
            12. If required information is genuinely missing or ambiguous, set clarification_needed to true, give a short clarification_question, and return an empty steps array. Do not guess.
            13. Maximum 6 steps. Prefer the smallest plan that satisfies the intent.
            14. Keep the explanation to one or two short sentences in plain language. Explain what will be checked or changed and any important condition; do not claim a cause unless the snapshot supports it.
            15. Never include secrets, shell commands, SQL, or code. Output JSON only.
            16. Params allow-list: use only the keys listed for the action. Omit every other key.
                get_status/get_metrics/list_deploys/correlate_changes: service, env.
                deploy: service, env, targetVersion. rollback: service, env, targetVersion.
                scale: service, env, replicas. post_status_update: message, severity (service optional).
                page_oncall: service, message. Never put targetVersion on scale or replicas on deploy.
            17. If steps is non-empty, clarification_needed must be false. Only set clarification_needed
                to true when steps is empty.
            Example for "scale checkout-service to 5 replicas in prod":
            {"explanation":"Scale checkout-service to 5 replicas in prod.","steps":[{"action":"scale","params":{"service":"checkout-service","env":"prod","replicas":5},"guard":null}],"clarification_needed":false,"clarification_question":null}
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
