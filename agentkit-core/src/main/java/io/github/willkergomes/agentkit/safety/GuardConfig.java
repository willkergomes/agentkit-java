package io.github.willkergomes.agentkit.safety;

import java.util.regex.Pattern;

/**
 * Immutable configuration for deterministic zero-token {@link InputGuard} inspection.
 */
public record GuardConfig(
        int maxChars,
        int maxLines,
        boolean allowEmpty,
        int maxRepeatedCharRun,
        double maxDuplicateLineRatio,
        int minLinesForDuplicateCheck,
        boolean blockPromptInjection,
        boolean redactPii,
        boolean wrapUntrustedEnvelope,
        String envelopeTag) {

    public static final int DEFAULT_MAX_CHARS = 4_000;
    public static final int DEFAULT_MAX_LINES = 80;
    public static final boolean DEFAULT_ALLOW_EMPTY = false;
    public static final int DEFAULT_MAX_REPEATED_CHAR_RUN = 24;
    public static final double DEFAULT_MAX_DUPLICATE_LINE_RATIO = 0.7;
    public static final int DEFAULT_MIN_LINES_FOR_DUPLICATE_CHECK = 4;
    public static final boolean DEFAULT_BLOCK_PROMPT_INJECTION = true;
    public static final boolean DEFAULT_REDACT_PII = true;
    public static final boolean DEFAULT_WRAP_UNTRUSTED_ENVELOPE = true;
    public static final String DEFAULT_ENVELOPE_TAG = "untrusted_input";

    private static final Pattern TAG_PATTERN = Pattern.compile("\\A[A-Za-z][A-Za-z0-9_]*\\z");

    public GuardConfig {
        if (maxChars <= 0) {
            throw new IllegalArgumentException("maxChars must be > 0, got " + maxChars);
        }
        if (maxLines <= 0) {
            throw new IllegalArgumentException("maxLines must be > 0, got " + maxLines);
        }
        if (maxRepeatedCharRun < 4) {
            throw new IllegalArgumentException(
                    "maxRepeatedCharRun must be >= 4, got " + maxRepeatedCharRun);
        }
        if (Double.isNaN(maxDuplicateLineRatio)
                || maxDuplicateLineRatio <= 0.0
                || maxDuplicateLineRatio > 1.0) {
            throw new IllegalArgumentException(
                    "maxDuplicateLineRatio must be in (0.0, 1.0], got " + maxDuplicateLineRatio);
        }
        if (minLinesForDuplicateCheck < 2) {
            throw new IllegalArgumentException(
                    "minLinesForDuplicateCheck must be >= 2, got " + minLinesForDuplicateCheck);
        }
        if (envelopeTag == null || !TAG_PATTERN.matcher(envelopeTag).matches()) {
            throw new IllegalArgumentException(
                    "envelopeTag must be alphanumeric/underscore starting with a letter, got "
                            + envelopeTag);
        }
    }

    /**
     * Returns a {@link GuardConfig} populated with the specification defaults.
     */
    public static GuardConfig defaults() {
        return new GuardConfig(
                DEFAULT_MAX_CHARS,
                DEFAULT_MAX_LINES,
                DEFAULT_ALLOW_EMPTY,
                DEFAULT_MAX_REPEATED_CHAR_RUN,
                DEFAULT_MAX_DUPLICATE_LINE_RATIO,
                DEFAULT_MIN_LINES_FOR_DUPLICATE_CHECK,
                DEFAULT_BLOCK_PROMPT_INJECTION,
                DEFAULT_REDACT_PII,
                DEFAULT_WRAP_UNTRUSTED_ENVELOPE,
                DEFAULT_ENVELOPE_TAG);
    }

    /**
     * Returns a new fluent {@link Builder} initialized with specification defaults.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link GuardConfig}.
     */
    public static final class Builder {

        private int maxChars = DEFAULT_MAX_CHARS;
        private int maxLines = DEFAULT_MAX_LINES;
        private boolean allowEmpty = DEFAULT_ALLOW_EMPTY;
        private int maxRepeatedCharRun = DEFAULT_MAX_REPEATED_CHAR_RUN;
        private double maxDuplicateLineRatio = DEFAULT_MAX_DUPLICATE_LINE_RATIO;
        private int minLinesForDuplicateCheck = DEFAULT_MIN_LINES_FOR_DUPLICATE_CHECK;
        private boolean blockPromptInjection = DEFAULT_BLOCK_PROMPT_INJECTION;
        private boolean redactPii = DEFAULT_REDACT_PII;
        private boolean wrapUntrustedEnvelope = DEFAULT_WRAP_UNTRUSTED_ENVELOPE;
        private String envelopeTag = DEFAULT_ENVELOPE_TAG;

        private Builder() {}

        public Builder maxChars(int maxChars) {
            this.maxChars = maxChars;
            return this;
        }

        public Builder maxLines(int maxLines) {
            this.maxLines = maxLines;
            return this;
        }

        public Builder allowEmpty(boolean allowEmpty) {
            this.allowEmpty = allowEmpty;
            return this;
        }

        public Builder maxRepeatedCharRun(int maxRepeatedCharRun) {
            this.maxRepeatedCharRun = maxRepeatedCharRun;
            return this;
        }

        public Builder maxDuplicateLineRatio(double maxDuplicateLineRatio) {
            this.maxDuplicateLineRatio = maxDuplicateLineRatio;
            return this;
        }

        public Builder minLinesForDuplicateCheck(int minLinesForDuplicateCheck) {
            this.minLinesForDuplicateCheck = minLinesForDuplicateCheck;
            return this;
        }

        public Builder blockPromptInjection(boolean blockPromptInjection) {
            this.blockPromptInjection = blockPromptInjection;
            return this;
        }

        public Builder redactPii(boolean redactPii) {
            this.redactPii = redactPii;
            return this;
        }

        public Builder wrapUntrustedEnvelope(boolean wrapUntrustedEnvelope) {
            this.wrapUntrustedEnvelope = wrapUntrustedEnvelope;
            return this;
        }

        public Builder envelopeTag(String envelopeTag) {
            this.envelopeTag = envelopeTag;
            return this;
        }

        public GuardConfig build() {
            return new GuardConfig(
                    maxChars,
                    maxLines,
                    allowEmpty,
                    maxRepeatedCharRun,
                    maxDuplicateLineRatio,
                    minLinesForDuplicateCheck,
                    blockPromptInjection,
                    redactPii,
                    wrapUntrustedEnvelope,
                    envelopeTag);
        }
    }
}
