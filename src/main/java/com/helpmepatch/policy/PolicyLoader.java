package com.helpmepatch.policy;

import com.helpmepatch.action.ActionRegistry;
import com.helpmepatch.domain.RiskTier;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class PolicyLoader {
    private static final Set<String> RESERVED =
        Set.of("set_flag", "freeze_deploys");
    private static final Set<String> ROLES =
        Set.of("engineer", "release_lead", "admin");

    private final ActionRegistry actions;
    private final PredicateRegistry predicates;

    public PolicyLoader(ActionRegistry actions, PredicateRegistry predicates) {
        this.actions = actions;
        this.predicates = predicates;
    }

    public PolicyConfig load() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("policy.yaml")) {
            if (in == null) {
                throw new IllegalStateException("policy.yaml not found on classpath");
            }
            return parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    PolicyConfig parse(InputStream in) {
        Map<String, Object> root = asMap(new Yaml().load(in), "policy");
        Object version = root.get("version");
        if (version == null || !"3.0".equals(String.valueOf(version))) {
            throw new IllegalArgumentException("Unsupported policy version: " + version);
        }

        Set<String> knownActions = new HashSet<>(actions.enabledNames());
        knownActions.addAll(RESERVED);

        List<PolicyRule> rules = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object rawRule : asList(root.get("rules"), "rules")) {
            Map<String, Object> rule = asMap(rawRule, "rule");
            String id = string(rule.get("id"), "rule id");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("Duplicate rule id: " + id);
            }

            List<String> ruleActions = stringList(rule.get("actions"));
            for (String action : ruleActions) {
                if (!knownActions.contains(action)) {
                    throw new IllegalArgumentException(
                        "Rule " + id + " names unknown action: " + action);
                }
            }

            List<String> when = stringList(rule.get("when"));
            for (String predicate : when) {
                if (!predicates.names().contains(predicate)) {
                    throw new IllegalArgumentException(
                        "Rule " + id + " names unknown predicate: " + predicate);
                }
            }

            RiskTier risk = rule.get("risk") == null
                ? null : RiskTier.valueOf(string(rule.get("risk"), "risk"));
            String effect = rule.get("effect") == null
                ? null : string(rule.get("effect"), "effect");
            if (effect != null) {
                parseVerdict(effect);
            }

            Map<String, String> effects = null;
            if (rule.get("effects") != null) {
                effects = new LinkedHashMap<>();
                for (Map.Entry<String, Object> entry : asMap(rule.get("effects"), "effects").entrySet()) {
                    if (!ROLES.contains(entry.getKey())) {
                        throw new IllegalArgumentException(
                            "Rule " + id + " names unknown role: " + entry.getKey());
                    }
                    String raw = string(entry.getValue(), "effect");
                    parseVerdict(raw);
                    effects.put(entry.getKey(), raw);
                }
            }

            if (effect == null && effects == null) {
                throw new IllegalArgumentException("Rule " + id + " has no effect");
            }

            rules.add(new PolicyRule(id, ruleActions, risk, when, effect, effects,
                rule.get("deny_reason") == null ? null : string(rule.get("deny_reason"), "deny_reason"),
                rule.get("suggested_alternative") == null
                    ? null : string(rule.get("suggested_alternative"), "suggested_alternative")));
        }
        return new PolicyConfig("3.0", List.copyOf(rules));
    }

    static void parseVerdict(String raw) {
        if ("ALLOW".equals(raw) || "DENY".equals(raw)) {
            return;
        }
        if (raw != null && raw.startsWith("NEEDS_APPROVAL(") && raw.endsWith(")")) {
            String role = raw.substring("NEEDS_APPROVAL(".length(), raw.length() - 1);
            if (ROLES.contains(role)) {
                return;
            }
        }
        throw new IllegalArgumentException("Invalid verdict: " + raw);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value, String name) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalArgumentException("Expected object for " + name);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value, String name) {
        if (value instanceof List<?> list) {
            return (List<Object>) list;
        }
        throw new IllegalArgumentException("Expected list for " + name);
    }

    private static List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (Object item : asList(value, "list")) {
            values.add(string(item, "list item"));
        }
        return List.copyOf(values);
    }

    private static String string(Object value, String name) {
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("Missing " + name);
        }
        return String.valueOf(value);
    }
}
