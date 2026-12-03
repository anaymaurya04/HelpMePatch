package com.helpmepatch.planner;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IntentNormalizer {
    public static final String INVESTIGATE = "INVESTIGATE";
    public static final String INVESTIGATE_ROLLBACK = "INVESTIGATE_ROLLBACK";
    public static final String ROLLBACK = "ROLLBACK";
    public static final String DEPLOY = "DEPLOY";
    public static final String SCALE = "SCALE";
    public static final String STATUS = "STATUS";
    public static final String PAGE = "PAGE";
    public static final String ERROR_ONLY = "ERROR_ONLY";
    public static final String AMBIGUOUS = "AMBIGUOUS";
    public static final String UNKNOWN = "UNKNOWN";

    private static final Pattern VERSION =
        Pattern.compile("v\\d+\\.\\d+\\.\\d+(-[a-z0-9]+)?");
    private static final Pattern NUMBER = Pattern.compile("\\b(\\d{1,2})\\b");

    public record NormalizedIntent(
        String service, String env, String targetVersion, Integer replicas,
        String severity, String message, String kind) {
    }

    private IntentNormalizer() {
    }

    public static NormalizedIntent normalize(String intent, PlannerSnapshot snapshot) {
        String text = intent == null ? "" : intent;
        String lower = text.toLowerCase();

        Set<String> distinct = new LinkedHashSet<>();
        for (PlannerSnapshot.ServiceSnapshot service : snapshot.services()) {
            String name = service.service();
            if (containsWord(lower, name)) {
                distinct.add(name);
            } else {
                String shortName = name.endsWith("-service")
                    ? name.substring(0, name.length() - "-service".length()) : name;
                if (!shortName.isEmpty() && containsWord(lower, shortName)) {
                    distinct.add(name);
                }
            }
        }
        List<String> services = new ArrayList<>(distinct);

        String env = (lower.contains("staging") || lower.contains("stage")
            || lower.contains("stg")) ? "staging" : "prod";
        String version = firstMatch(VERSION, text);
        Integer replicas = null;
        if (lower.contains("scale") || lower.contains("replica")) {
            Matcher matcher = NUMBER.matcher(text);
            while (matcher.find()) {
                int n = Integer.parseInt(matcher.group(1));
                if (n >= 1 && n <= 20) {
                    replicas = n;
                    break;
                }
            }
        }
        String severity = (lower.contains("critical") || lower.contains("crit"))
            ? "CRIT" : lower.contains("warn") ? "WARN" : "INFO";

        boolean investigation = lower.contains("investigate")
            || lower.contains("why") || lower.contains("errors")
            || lower.contains("500") || lower.contains("failing")
            || lower.contains("error");
        boolean rollback = lower.contains("roll back") || lower.contains("rollback")
            || lower.contains("revert") || lower.contains("last healthy");
        boolean deploy = lower.contains("deploy");
        boolean scale = lower.contains("scale");
        boolean status = lower.contains("status update") || lower.contains("post status")
            || lower.contains("tell") || lower.contains("post an update");
        boolean page = lower.contains("page") || lower.contains("on-call")
            || lower.contains("oncall");

        String kind;
        if (services.size() > 1) {
            kind = AMBIGUOUS;
        } else if (rollback && investigation) {
            kind = INVESTIGATE_ROLLBACK;
        } else if (rollback) {
            kind = ROLLBACK;
        } else if (investigation) {
            kind = services.isEmpty() ? UNKNOWN : INVESTIGATE;
        } else if (deploy) {
            kind = DEPLOY;
        } else if (scale) {
            kind = SCALE;
        } else if (status) {
            kind = STATUS;
        } else if (page) {
            kind = PAGE;
        } else if (!services.isEmpty() && lower.contains("error")) {
            kind = ERROR_ONLY;
        } else {
            kind = UNKNOWN;
        }

        String service = services.size() == 1 ? services.get(0) : null;
        if (service == null && !STATUS.equals(kind)) {
            if (AMBIGUOUS.equals(kind)) {
                kind = AMBIGUOUS;
            } else if (!UNKNOWN.equals(kind)) {
                kind = UNKNOWN;
            }
        }
        return new NormalizedIntent(service, env, version, replicas, severity, text.trim(), kind);
    }

    private static boolean containsWord(String text, String word) {
        return Pattern.compile("(?<![a-z0-9-])" + Pattern.quote(word.toLowerCase())
            + "(?![a-z0-9-])").matcher(text).find();
    }

    private static String firstMatch(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group() : null;
    }
}
