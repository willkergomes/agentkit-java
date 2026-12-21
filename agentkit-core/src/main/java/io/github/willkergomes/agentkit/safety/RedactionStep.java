package io.github.willkergomes.agentkit.safety;

import java.util.Objects;

/**
 * Result of a single {@link TextRedactor} pass over input text.
 *
 * @param sanitizedText text after replacing matched patterns
 * @param count number of matches replaced in this step (non-negative)
 */
public record RedactionStep(String sanitizedText, int count) {

    public RedactionStep {
        Objects.requireNonNull(sanitizedText, "sanitizedText must not be null");
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0, got " + count);
        }
    }
}
