package io.github.willkergomes.agentkit.structured;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable conversational draft state persisted between turns.
 */
public record DialogueState(
        int turnCount,
        Map<String, Object> currentDraft,
        List<ChatMessage> recentMessages,
        DialogueStatus status) {

    public DialogueState {
        if (turnCount < 0) {
            throw new IllegalArgumentException("turnCount must be >= 0, got " + turnCount);
        }
        currentDraft =
                currentDraft == null
                        ? Map.of()
                        : Collections.unmodifiableMap(Normalizers.deepCopyMap(currentDraft));
        recentMessages = recentMessages == null ? List.of() : List.copyOf(recentMessages);
        status = status == null ? DialogueStatus.COLLECTING : status;
    }

    public static DialogueState initial() {
        return new DialogueState(0, Map.of(), List.of(), DialogueStatus.COLLECTING);
    }

    public static DialogueState initial(Map<String, Object> initialDraft) {
        return new DialogueState(0, initialDraft, List.of(), DialogueStatus.COLLECTING);
    }
}
