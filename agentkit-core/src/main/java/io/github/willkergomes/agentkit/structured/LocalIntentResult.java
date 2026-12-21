package io.github.willkergomes.agentkit.structured;

import java.util.Collections;
import java.util.Map;

/**
 * Outcome returned by a zero-token {@link IntentRouter} when a turn can be resolved deterministically without an LLM.
 */
public record LocalIntentResult(
        boolean handled,
        String replyText,
        Map<String, Object> draftPatch,
        String intentName) {

    public LocalIntentResult {
        replyText = replyText == null ? "" : replyText;
        draftPatch =
                draftPatch == null
                        ? Map.of()
                        : Collections.unmodifiableMap(Normalizers.deepCopyMap(draftPatch));
        intentName = intentName == null ? "" : intentName;
    }

    public static LocalIntentResult handled(String intentName, String replyText) {
        return new LocalIntentResult(true, replyText, Map.of(), intentName);
    }

    public static LocalIntentResult handled(
            String intentName, String replyText, Map<String, Object> draftPatch) {
        return new LocalIntentResult(true, replyText, draftPatch, intentName);
    }
}
