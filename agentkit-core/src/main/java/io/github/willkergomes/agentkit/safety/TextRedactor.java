package io.github.willkergomes.agentkit.safety;

/**
 * Redacts a specific category of sensitive tokens or PII from text.
 */
public interface TextRedactor {

    /**
     * Stable redactor identifier used as the key in {@link RedactionResult#countsByKind()}.
     */
    String name();

    /**
     * Applies redaction to {@code text} and returns the sanitized text with replacement count.
     */
    RedactionStep redact(String text);
}
