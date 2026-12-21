package io.github.willkergomes.agentkit.budget;

/**
 * Canonical classification of LLM provider failures.
 */
public enum ErrorKind {
    TRANSIENT_RATE_LIMIT,
    FATAL_QUOTA_DAILY,
    FATAL_SPEND_CAP,
    AUTH_ERROR,
    MODEL_NOT_FOUND,
    INVALID_REQUEST,
    PROVIDER_5XX,
    NETWORK
}
