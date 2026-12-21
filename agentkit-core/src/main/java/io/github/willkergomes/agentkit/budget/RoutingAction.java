package io.github.willkergomes.agentkit.budget;

/**
 * Pre-flight admission control decision emitted by {@link BudgetRouter} and {@link GuardedBudgetRouter}.
 */
public enum RoutingAction {
    ALLOW,
    WAIT,
    FALLBACK,
    DOWNGRADE,
    DEFER_BATCH,
    DENY,
    DENY_ACTOR_QUOTA
}
