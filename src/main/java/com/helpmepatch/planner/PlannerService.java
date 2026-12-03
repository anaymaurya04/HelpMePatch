package com.helpmepatch.planner;

import org.springframework.stereotype.Service;

@Service
public class PlannerService {
    private final SnapshotBuilder snapshotBuilder;
    private final GeminiClient gemini;
    private final PlanParser parser;
    private final PlanValidator validator;
    private final FallbackPlanner fallback;
    private final PlanCache cache;
    private final PlannerProperties properties;

    public PlannerService(SnapshotBuilder snapshotBuilder, GeminiClient gemini,
                          PlanParser parser, PlanValidator validator,
                          FallbackPlanner fallback, PlanCache cache,
                          PlannerProperties properties) {
        this.snapshotBuilder = snapshotBuilder;
        this.gemini = gemini;
        this.parser = parser;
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
            return proposal(parseAndValidate(raw, sessionId));
        } catch (PlanInvalidException first) {
            try {
                String raw = gemini.generate(PromptLibrary.systemPrompt(),
                    RepairPrompt.build(intent, snapshot, first.errors()),
                    PromptLibrary.responseSchema());
                return proposal(parseAndValidate(raw, sessionId));
            } catch (RuntimeException second) {
                return safeFallback(intent, snapshot, sessionId);
            }
        } catch (RuntimeException unavailable) {
            return safeFallback(intent, snapshot, sessionId);
        }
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

    private Plan parseAndValidate(String raw, String sessionId) {
        return validator.validate(parser.parse(raw), sessionId);
    }

    private PlanProposal proposal(Plan plan) {
        return new PlanProposal("GEMINI", plan, plan.explanation(),
            plan.clarificationNeeded(), plan.clarificationQuestion());
    }
}
