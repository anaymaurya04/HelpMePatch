package com.helpmepatch.planner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class PlannerService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PlannerService.class);

    private final SnapshotBuilder snapshotBuilder;
    private final GeminiClient gemini;
    private final PlanParser parser;
    private final PlanResolver resolver;
    private final PlanValidator validator;
    private final FallbackPlanner fallback;
    private final PlanCache cache;
    private final PlannerProperties properties;

    public PlannerService(SnapshotBuilder snapshotBuilder, GeminiClient gemini,
                          PlanParser parser, PlanResolver resolver, PlanValidator validator,
                          FallbackPlanner fallback, PlanCache cache,
                          PlannerProperties properties) {
        this.snapshotBuilder = snapshotBuilder;
        this.gemini = gemini;
        this.parser = parser;
        this.resolver = resolver;
        this.validator = validator;
        this.fallback = fallback;
        this.cache = cache;
        this.properties = properties;
    }

    public PlanProposal propose(String intent, String sessionId) {
        PlannerSnapshot snapshot = snapshotBuilder.build(sessionId);
        PlanProposal cached = cache.get(intent, snapshot.hash());
        if (cached != null) {
            return cached;
        }

        PlanProposal proposal;
        if (properties.geminiActive()) {
            proposal = proposeWithGemini(intent, sessionId, snapshot);
        } else {
            proposal = safeFallback(intent, snapshot, sessionId);
        }
        cache.put(intent, snapshot.hash(), proposal);
        return proposal;
    }

    private PlanProposal proposeWithGemini(String intent, String sessionId,
                                           PlannerSnapshot snapshot) {
        try {
            String raw = gemini.generate(PromptLibrary.systemPrompt(),
                PromptLibrary.userPrompt(intent, snapshot), PromptLibrary.responseSchema());
            return proposalOrSafeFallback(parseAndValidate(raw, intent, sessionId, snapshot), intent,
                sessionId, snapshot);
        } catch (PlanInvalidException first) {
            LOGGER.warn("Gemini plan failed validation ({} issues: {}); attempting one repair.",
                first.errors().size(), validationIssueCodes(first.errors()));
            try {
                String raw = gemini.generate(PromptLibrary.systemPrompt(),
                    RepairPrompt.build(intent, snapshot, first.errors()),
                    PromptLibrary.responseSchema());
                return proposalOrSafeFallback(
                    parseAndValidate(raw, intent, sessionId, snapshot), intent,
                    sessionId, snapshot);
            } catch (RuntimeException second) {
                LOGGER.warn("Gemini repair failed ({}); using built-in planner.",
                    failureSummary(second));
                return safeFallback(intent, snapshot, sessionId);
            }
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Gemini request failed ({}); using built-in planner.",
                failureSummary(unavailable));
            return safeFallback(intent, snapshot, sessionId);
        }
    }

    private PlanProposal proposalOrSafeFallback(Plan plan, String intent, String sessionId,
                                                PlannerSnapshot snapshot) {
        if (plan.clarificationNeeded()) {
            PlanProposal fallbackProposal = safeFallback(intent, snapshot, sessionId);
            if (!fallbackProposal.clarificationNeeded()) {
                LOGGER.warn("Gemini requested clarification although a safe plan was available; "
                    + "using the built-in planner.");
                return fallbackProposal;
            }
        }
        return proposal(plan);
    }

    private static String failureSummary(RuntimeException failure) {
        if (failure instanceof PlanInvalidException invalid) {
            return "plan validation " + validationIssueCodes(invalid.errors());
        }
        return failure instanceof GeminiException
            ? failure.getMessage()
            : failure.getClass().getSimpleName();
    }

    static List<String> validationIssueCodes(List<String> errors) {
        return errors.stream().map(PlannerService::validationIssueCode).distinct().toList();
    }

    private static String validationIssueCode(String error) {
        if (error.startsWith("malformed JSON:")) return "malformed_json";
        if (error.contains("unknown action ")) return "unknown_action";
        if (error.contains("missing param ")) return "missing_required_param";
        if (error.contains("unknown param ")) return "unknown_param";
        if (error.contains("unknown service/env ")) return "unknown_service_or_env";
        if (error.contains("unknown version ")) return "unknown_version";
        if (error.contains("target version equals current version")) return "target_is_current";
        if (error.contains("not healthy")) return "unhealthy_target";
        if (error.contains("guard metric")) return "invalid_guard_metric";
        if (error.contains("guard op")) return "invalid_guard_operator";
        if (error.contains("guard value")) return "missing_guard_value";
        if (error.contains("error_rate guard")) return "error_rate_out_of_range";
        if (error.contains("latency_ms guard")) return "latency_out_of_range";
        if (error.contains("non-compensable")) return "unsafe_action_order";
        if (error.contains("steps must not be empty")) return "empty_steps";
        if (error.contains("at most 6 steps")) return "too_many_steps";
        if (error.contains("must be")) return "invalid_parameter";
        return "invalid_plan";
    }

    private PlanProposal safeFallback(String intent, PlannerSnapshot snapshot,
                                      String sessionId) {
        PlanProposal proposal = fallback.plan(intent, snapshot, sessionId);
        if (proposal.clarificationNeeded() || proposal.plan() == null) {
            return proposal;
        }
        try {
            Plan checked = validator.validate(proposal.plan(), sessionId);
            return new PlanProposal(proposal.source(), checked, checked.explanation(),
                checked.clarificationNeeded(), checked.clarificationQuestion());
        } catch (PlanInvalidException e) {
            Plan clarification = new Plan("I could not build a safe plan.",
                java.util.List.of(), true,
                "I could not build a safe plan from that request. Please name the service "
                    + "and the outcome you want.");
            return new PlanProposal(proposal.source(), clarification,
                clarification.explanation(), true, clarification.clarificationQuestion());
        }
    }

    private Plan parseAndValidate(String raw, String intent, String sessionId,
                                  PlannerSnapshot snapshot) {
        Plan parsed = parser.parse(raw);
        if (parsed.clarificationNeeded() || parsed.steps() == null || parsed.steps().isEmpty()) {
            return validator.validate(parsed, sessionId);
        }
        IntentNormalizer.NormalizedIntent normalized = IntentNormalizer.normalize(intent, snapshot);
        ResolvedPlan resolved = resolver.resolve(parsed, sessionId, normalized);
        if (!resolved.errors().isEmpty()) {
            throw new PlanInvalidException(resolved.errors());
        }
        return validator.validate(resolved.plan(), sessionId);
    }

    private PlanProposal proposal(Plan plan) {
        return new PlanProposal("GEMINI", plan, plan.explanation(),
            plan.clarificationNeeded(), plan.clarificationQuestion());
    }
}
