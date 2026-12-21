package io.github.willkergomes.agentkit.structured;

import java.util.Map;
import java.util.Optional;

/**
 * Zero-token deterministic intent router evaluated before invoking the LLM in {@link ConversationalDraftEngine}.
 */
@FunctionalInterface
public interface IntentRouter {

    /**
     * Attempts to handle the user message locally; returns empty if LLM drafting is required.
     */
    Optional<LocalIntentResult> route(String userMessage, Map<String, Object> currentDraft);
}
