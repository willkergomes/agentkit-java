package io.github.willkergomes.agentkit.structured;

import java.util.List;
import java.util.Set;

/**
 * Immutable configuration for {@link ConversationalDraftEngine}.
 */
public record DialogueConfig(
        int maxTurns,
        int historyWindow,
        int maxMessageChars,
        String thinkingLevel,
        List<String> requiredFields,
        Set<String> protectedKeys,
        String promptTemplate) {

    public static final int DEFAULT_MAX_TURNS = 6;
    public static final int DEFAULT_HISTORY_WINDOW = 4;
    public static final int DEFAULT_MAX_MESSAGE_CHARS = 500;
    public static final String DEFAULT_THINKING_LEVEL = "LOW";

    public DialogueConfig {
        if (maxTurns < 1) {
            throw new IllegalArgumentException("maxTurns must be >= 1, got " + maxTurns);
        }
        if (historyWindow < 0) {
            throw new IllegalArgumentException("historyWindow must be >= 0, got " + historyWindow);
        }
        if (maxMessageChars <= 0) {
            throw new IllegalArgumentException(
                    "maxMessageChars must be > 0, got " + maxMessageChars);
        }
        thinkingLevel =
                (thinkingLevel == null || thinkingLevel.isBlank())
                        ? DEFAULT_THINKING_LEVEL
                        : thinkingLevel;
        requiredFields = requiredFields == null ? List.of() : List.copyOf(requiredFields);
        protectedKeys = protectedKeys == null ? Set.of() : Set.copyOf(protectedKeys);
    }

    public static DialogueConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link DialogueConfig}.
     */
    public static final class Builder {
        private int maxTurns = DEFAULT_MAX_TURNS;
        private int historyWindow = DEFAULT_HISTORY_WINDOW;
        private int maxMessageChars = DEFAULT_MAX_MESSAGE_CHARS;
        private String thinkingLevel = DEFAULT_THINKING_LEVEL;
        private List<String> requiredFields = List.of();
        private Set<String> protectedKeys = Set.of();
        private String promptTemplate;

        private Builder() {}

        public Builder maxTurns(int maxTurns) {
            this.maxTurns = maxTurns;
            return this;
        }

        public Builder historyWindow(int historyWindow) {
            this.historyWindow = historyWindow;
            return this;
        }

        public Builder maxMessageChars(int maxMessageChars) {
            this.maxMessageChars = maxMessageChars;
            return this;
        }

        public Builder thinkingLevel(String thinkingLevel) {
            this.thinkingLevel = thinkingLevel;
            return this;
        }

        public Builder requiredFields(List<String> requiredFields) {
            this.requiredFields = requiredFields;
            return this;
        }

        public Builder protectedKeys(Set<String> protectedKeys) {
            this.protectedKeys = protectedKeys;
            return this;
        }

        public Builder promptTemplate(String promptTemplate) {
            this.promptTemplate = promptTemplate;
            return this;
        }

        public DialogueConfig build() {
            return new DialogueConfig(
                    maxTurns,
                    historyWindow,
                    maxMessageChars,
                    thinkingLevel,
                    requiredFields,
                    protectedKeys,
                    promptTemplate);
        }
    }
}
