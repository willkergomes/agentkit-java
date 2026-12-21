package io.github.willkergomes.agentkit.structured;

/**
 * Immutable configuration for stateless targeted repair in {@link StructuredPipeline}.
 */
public record RepairConfig(
        int maxAttempts,
        String thinkingLevel,
        int maxRawExcerptChars,
        String promptTemplate) {

    public static final int DEFAULT_MAX_ATTEMPTS = 2;
    public static final String DEFAULT_THINKING_LEVEL = "LOW";
    public static final int DEFAULT_MAX_RAW_EXCERPT_CHARS = 1_500;

    public RepairConfig {
        if (maxAttempts < 0) {
            throw new IllegalArgumentException("maxAttempts must be >= 0, got " + maxAttempts);
        }
        thinkingLevel =
                (thinkingLevel == null || thinkingLevel.isBlank())
                        ? DEFAULT_THINKING_LEVEL
                        : thinkingLevel;
        if (maxRawExcerptChars <= 0) {
            throw new IllegalArgumentException(
                    "maxRawExcerptChars must be > 0, got " + maxRawExcerptChars);
        }
    }

    public static RepairConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link RepairConfig}.
     */
    public static final class Builder {
        private int maxAttempts = DEFAULT_MAX_ATTEMPTS;
        private String thinkingLevel = DEFAULT_THINKING_LEVEL;
        private int maxRawExcerptChars = DEFAULT_MAX_RAW_EXCERPT_CHARS;
        private String promptTemplate;

        private Builder() {}

        public Builder maxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
            return this;
        }

        public Builder thinkingLevel(String thinkingLevel) {
            this.thinkingLevel = thinkingLevel;
            return this;
        }

        public Builder maxRawExcerptChars(int maxRawExcerptChars) {
            this.maxRawExcerptChars = maxRawExcerptChars;
            return this;
        }

        public Builder promptTemplate(String promptTemplate) {
            this.promptTemplate = promptTemplate;
            return this;
        }

        public RepairConfig build() {
            return new RepairConfig(maxAttempts, thinkingLevel, maxRawExcerptChars, promptTemplate);
        }
    }
}
