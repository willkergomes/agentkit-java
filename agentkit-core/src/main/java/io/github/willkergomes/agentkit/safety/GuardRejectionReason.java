package io.github.willkergomes.agentkit.safety;

/**
 * Deterministic reasons why {@link InputGuard} may reject untrusted user input.
 */
public enum GuardRejectionReason {
    EMPTY_INPUT,
    MAX_CHARS_EXCEEDED,
    MAX_LINES_EXCEEDED,
    SPAM_REPETITION,
    PROMPT_INJECTION
}
