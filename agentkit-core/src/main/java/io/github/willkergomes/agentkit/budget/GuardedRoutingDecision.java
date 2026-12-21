package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Combined actor-quota and provider-routing decision emitted by {@link GuardedBudgetRouter}.
 */
public record GuardedRoutingDecision(
        RoutingDecision routing,
        ActorQuotaDecision actorDecision,
        String actorId,
        String scopeId,
        Modality modality) {

    public GuardedRoutingDecision {
        Objects.requireNonNull(routing, "routing must not be null");
        Objects.requireNonNull(actorDecision, "actorDecision must not be null");
        Objects.requireNonNull(actorId, "actorId must not be null");
        modality = modality == null ? Modality.TEXT : modality;
    }

    public RoutingAction action() {
        return routing.action();
    }
}
