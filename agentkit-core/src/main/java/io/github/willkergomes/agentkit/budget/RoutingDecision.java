package io.github.willkergomes.agentkit.budget;

import java.util.List;
import java.util.Objects;

/**
 * Pre-flight routing decision emitted by {@link BudgetRouter#planCall(CallSpec)}.
 */
public record RoutingDecision(
        RoutingAction action,
        AccountProfile profile,
        TokenEstimate estimate,
        double waitSeconds,
        ThinkingLevel effectiveThinkingLevel,
        String reservationId,
        String reason,
        List<RejectedProfile> rejectedProfiles) {

    public RoutingDecision {
        Objects.requireNonNull(action, "action must not be null");
        reason = reason == null ? "" : reason;
        rejectedProfiles = rejectedProfiles == null ? List.of() : List.copyOf(rejectedProfiles);
    }

    /**
     * Profile rejection reason recorded during candidate evaluation.
     */
    public record RejectedProfile(String profileId, String reason) {

        public RejectedProfile {
            Objects.requireNonNull(profileId, "profileId must not be null");
            reason = reason == null ? "" : reason;
        }
    }
}
