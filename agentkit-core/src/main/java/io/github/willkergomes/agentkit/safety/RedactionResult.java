package io.github.willkergomes.agentkit.safety;

import java.util.Map;
import java.util.Objects;

/**
 * Sanitized text and aggregate redaction counts by kind.
 * Never stores or logs raw secret or PII values.
 *
 * @param sanitizedText text after redactions (or original text when redaction is skipped)
 * @param countsByKind immutable map of redactor name to positive replacement count
 */
public record RedactionResult(String sanitizedText, Map<String, Integer> countsByKind) {

    public RedactionResult {
        Objects.requireNonNull(sanitizedText, "sanitizedText must not be null");
        countsByKind = countsByKind == null ? Map.of() : Map.copyOf(countsByKind);
        for (Map.Entry<String, Integer> entry : countsByKind.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new IllegalArgumentException("countsByKind keys must be non-blank");
            }
            if (entry.getValue() < 0) {
                throw new IllegalArgumentException(
                        "countsByKind count must be >= 0 for " + entry.getKey());
            }
        }
    }

    /**
     * Returns an empty redaction result carrying {@code text} with zero redactions.
     */
    public static RedactionResult empty(String text) {
        return new RedactionResult(text, Map.of());
    }

    /**
     * Total number of redactions applied across all kinds.
     */
    public int totalRedactions() {
        int total = 0;
        for (int count : countsByKind.values()) {
            total += count;
        }
        return total;
    }

    @Override
    public String toString() {
        return "RedactionResult[totalRedactions="
                + totalRedactions()
                + ", countsByKind="
                + countsByKind
                + "]";
    }
}
