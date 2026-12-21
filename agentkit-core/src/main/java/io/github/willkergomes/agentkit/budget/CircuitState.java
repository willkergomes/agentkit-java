package io.github.willkergomes.agentkit.budget;

/**
 * Per-profile circuit breaker state.
 */
public enum CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}
