package io.github.willkergomes.agentkit.structured;

import java.util.List;
import java.util.Objects;

/**
 * Immutable result of a single {@link ConversationalDraftEngine#step(DialogueState, String)} turn.
 */
public record DialogueTurnResult(
        DialogueState state,
        DialogueStatus status,
        List<String> missingFields,
        boolean usedLlm,
        String replyText,
        String intentName,
        int inputTokens,
        int outputTokens,
        int thinkingTokens,
        long latencyMs,
        PipelineResult pipelineResult) {

    public DialogueTurnResult {
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(status, "status must not be null");
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
        replyText = replyText == null ? "" : replyText;
        intentName = intentName == null ? "" : intentName;
        if (inputTokens < 0 || outputTokens < 0 || thinkingTokens < 0) {
            throw new IllegalArgumentException("Token counts must be >= 0");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be >= 0");
        }
    }

    public int totalTokens() {
        return inputTokens + outputTokens + thinkingTokens;
    }
}
