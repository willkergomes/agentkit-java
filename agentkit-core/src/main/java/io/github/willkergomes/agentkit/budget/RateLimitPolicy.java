package io.github.willkergomes.agentkit.budget;

/**
 * Strategy when an eligible profile is temporarily saturated on minute rate limits.
 */
public enum RateLimitPolicy {
    SAME_TIER_FALLBACK_THEN_WAIT,
    WAIT,
    FALLBACK
}
