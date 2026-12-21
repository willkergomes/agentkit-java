package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Outcome of {@link ActorQuotaGuard#checkAndReserve}.
 */
public record ActorQuotaDecision(
        boolean allowed,
        String actorId,
        String planId,
        String reason,
        double retryAfterSec,
        String reservationId) {

    public ActorQuotaDecision {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(planId, "planId must not be null");
        reason = reason == null ? "" : reason;
    }

    public ActorQuotaDecision withoutReservation() {
        return new ActorQuotaDecision(allowed, actorId, planId, reason, retryAfterSec, null);
    }
}
