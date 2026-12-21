package io.github.willkergomes.agentkit.budget;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Composes {@link ActorQuotaGuard} in front of {@link BudgetRouter} without coupling their stores.
 */
public final class GuardedBudgetRouter {

    private final BudgetRouter router;
    private final ActorQuotaGuard actorGuard;

    public GuardedBudgetRouter(BudgetRouter router, ActorQuotaGuard actorGuard) {
        this.router = Objects.requireNonNull(router, "router must not be null");
        this.actorGuard = Objects.requireNonNull(actorGuard, "actorGuard must not be null");
    }

    public BudgetRouter router() {
        return router;
    }

    public ActorQuotaGuard actorGuard() {
        return actorGuard;
    }

    public GuardedRoutingDecision planCall(
            CallSpec spec, String actorId, String planId, String scopeId) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(actorId, "actorId must not be null");

        Modality modality = spec.modality();
        ActorPreEstimate pre = estimateForActor(spec, modality);

        ActorQuotaDecision actorDec =
                actorGuard.checkAndReserve(
                        actorId,
                        planId,
                        scopeId,
                        modality,
                        pre.estimatedTokens(),
                        pre.estimatedCostUsd(),
                        true,
                        ActorQuotaGuard.DEFAULT_RESERVATION_TTL);

        if (!actorDec.allowed()) {
            RoutingDecision denied =
                    new RoutingDecision(
                            RoutingAction.DENY_ACTOR_QUOTA,
                            null,
                            null,
                            actorDec.retryAfterSec(),
                            null,
                            null,
                            actorDec.reason(),
                            List.of());
            return new GuardedRoutingDecision(denied, actorDec, actorId, scopeId, modality);
        }

        RoutingDecision routing = router.planCall(spec);
        if (routing.action() != RoutingAction.ALLOW
                && routing.action() != RoutingAction.FALLBACK
                && routing.action() != RoutingAction.DOWNGRADE) {
            actorGuard.releaseReservation(actorDec.reservationId());
            actorDec = actorDec.withoutReservation();
        }
        return new GuardedRoutingDecision(routing, actorDec, actorId, scopeId, modality);
    }

    public void recordOutcome(
            GuardedRoutingDecision decision,
            CallSpec spec,
            ActualUsage usage,
            RateLimitSnapshot rateLimits) {
        Objects.requireNonNull(decision, "decision must not be null");
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(usage, "usage must not be null");

        RoutingDecision routing = decision.routing();
        if (routing.profile() != null && routing.estimate() != null) {
            router.recordOutcome(
                    routing.profile().profileId(),
                    spec,
                    routing.estimate(),
                    usage,
                    rateLimits,
                    routing.reservationId(),
                    routing.effectiveThinkingLevel());
        }
        actorGuard.recordUsage(
                decision.actorId(),
                decision.scopeId(),
                decision.modality(),
                usage.totalTokens(),
                usage.costUsd(),
                decision.actorDecision().reservationId(),
                usage.timestampUtc());
    }

    public BreakerStatus recordError(GuardedRoutingDecision decision, ProviderError error) {
        Objects.requireNonNull(decision, "decision must not be null");
        Objects.requireNonNull(error, "error must not be null");

        actorGuard.releaseReservation(decision.actorDecision().reservationId());
        RoutingDecision routing = decision.routing();
        if (routing.profile() == null) {
            throw new IllegalStateException(
                    "Cannot record provider error for a decision without a profile");
        }
        return router.recordError(
                routing.profile().profileId(), error, routing.reservationId());
    }

    private ActorPreEstimate estimateForActor(CallSpec spec, Modality modality) {
        AccountProfile preferred =
                router.profiles().stream()
                        .filter(AccountProfile::enabled)
                        .min(
                                Comparator.comparingInt(
                                                (AccountProfile p) -> p.priorityFor(modality))
                                        .thenComparing(AccountProfile::profileId))
                        .orElse(null);
        if (preferred == null) {
            return new ActorPreEstimate(0, 0.0);
        }
        TokenEstimate est = router.estimator().estimate(spec, preferred, null);
        return new ActorPreEstimate(est.worstCaseTotalTokens(), est.estimatedCostUsd());
    }

    private record ActorPreEstimate(int estimatedTokens, double estimatedCostUsd) {}
}
