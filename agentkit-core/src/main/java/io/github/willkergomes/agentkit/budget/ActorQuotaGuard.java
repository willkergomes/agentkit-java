package io.github.willkergomes.agentkit.budget;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, Virtual-Thread-friendly per-actor quota checker and reservation guard.
 */
public final class ActorQuotaGuard {

    public static final Duration DEFAULT_RESERVATION_TTL = Duration.ofSeconds(120);

    private final ReentrantLock lock = new ReentrantLock();
    private final ActorQuotaStore store;
    private final PlanRegistry registry;
    private final Clock clock;

    public ActorQuotaGuard(ActorQuotaStore store, PlanRegistry registry) {
        this(store, registry, Clock.systemUTC());
    }

    public ActorQuotaGuard(ActorQuotaStore store, PlanRegistry registry, Clock clock) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public ActorQuotaDecision checkAndReserve(
            String actorId,
            String planId,
            String scopeId,
            Modality modality,
            int estimatedTokens,
            double estimatedCostUsd,
            boolean reserve,
            Duration ttl) {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Modality effModality = modality == null ? Modality.TEXT : modality;
        Duration effTtl = ttl != null ? ttl : DEFAULT_RESERVATION_TTL;

        lock.lock();
        try {
            ActorQuotaPolicy policy = registry.resolve(planId);
            if (policy.unlimited()) {
                return new ActorQuotaDecision(
                        true, actorId, policy.planId(), "unlimited_plan", 0.0, null);
            }

            Instant now = clock.instant();
            Instant dayStart = QuotaWindows.dayStartUtc(policy.quotaResetTz(), now);
            ActorUsageSnapshot usage = store.getUsage(actorId, scopeId, dayStart, now);

            if (policy.requestsPerMinute() != null) {
                int usedRpm = usage.requestsLastMinute() + usage.reservedRequestsMinute();
                if (usedRpm + 1 > policy.requestsPerMinute()) {
                    double retry = 60.0;
                    if (usage.oldestMinuteEventUtc() != null) {
                        retry =
                                Math.max(
                                        0.5,
                                        Duration.between(
                                                                now,
                                                                usage.oldestMinuteEventUtc()
                                                                        .plusSeconds(60))
                                                        .toMillis()
                                                / 1000.0);
                    }
                    double rounded = Math.round(retry * 1000.0) / 1000.0;
                    return new ActorQuotaDecision(
                            false,
                            actorId,
                            policy.planId(),
                            "actor_rpm_exceeded:" + usedRpm + "/" + policy.requestsPerMinute(),
                            rounded,
                            null);
                }
            }

            if (effModality == Modality.TEXT && policy.textRequestsPerDay() != null) {
                int usedTxt = usage.textRequestsToday() + usage.reservedTextToday();
                if (usedTxt + 1 > policy.textRequestsPerDay()) {
                    return new ActorQuotaDecision(
                            false,
                            actorId,
                            policy.planId(),
                            "actor_text_rpd_exceeded:"
                                    + usedTxt
                                    + "/"
                                    + policy.textRequestsPerDay(),
                            0.0,
                            null);
                }
            }

            if (effModality == Modality.MULTIMODAL) {
                if (policy.multimodalRequestsPerDay() != null) {
                    int usedMm =
                            usage.multimodalRequestsToday() + usage.reservedMultimodalToday();
                    if (usedMm + 1 > policy.multimodalRequestsPerDay()) {
                        return new ActorQuotaDecision(
                                false,
                                actorId,
                                policy.planId(),
                                "actor_multimodal_rpd_exceeded:"
                                        + usedMm
                                        + "/"
                                        + policy.multimodalRequestsPerDay(),
                                0.0,
                                null);
                    }
                }
                if (scopeId != null && policy.multimodalRequestsPerScope() != null) {
                    int usedScope =
                            usage.multimodalRequestsInScope()
                                    + usage.reservedMultimodalInScope();
                    if (usedScope + 1 > policy.multimodalRequestsPerScope()) {
                        return new ActorQuotaDecision(
                                false,
                                actorId,
                                policy.planId(),
                                "actor_multimodal_scope_exceeded:"
                                        + usedScope
                                        + "/"
                                        + policy.multimodalRequestsPerScope(),
                                0.0,
                                null);
                    }
                }
            }

            if (policy.estimatedTokensPerDay() != null) {
                int projTok =
                        usage.tokensToday()
                                + usage.reservedTokensToday()
                                + Math.max(0, estimatedTokens);
                if (projTok > policy.estimatedTokensPerDay()) {
                    return new ActorQuotaDecision(
                            false,
                            actorId,
                            policy.planId(),
                            "actor_tokens_per_day_exceeded:"
                                    + projTok
                                    + "/"
                                    + policy.estimatedTokensPerDay(),
                            0.0,
                            null);
                }
            }

            if (policy.dailyBudgetUsd() != null) {
                double projCost =
                        usage.spendTodayUsd()
                                + usage.reservedCostUsd()
                                + Math.max(0.0, estimatedCostUsd);
                if (projCost > policy.dailyBudgetUsd()) {
                    return new ActorQuotaDecision(
                            false,
                            actorId,
                            policy.planId(),
                            String.format(
                                    "actor_daily_budget_exceeded:%.6f/%.6f",
                                    projCost, policy.dailyBudgetUsd()),
                            0.0,
                            null);
                }
            }

            String resId = null;
            if (reserve) {
                resId =
                        store.reserve(
                                actorId,
                                scopeId,
                                effModality,
                                estimatedTokens,
                                estimatedCostUsd,
                                effTtl,
                                now);
            }
            return new ActorQuotaDecision(true, actorId, policy.planId(), "allowed", 0.0, resId);
        } finally {
            lock.unlock();
        }
    }

    public void releaseReservation(String reservationId) {
        if (reservationId != null && !reservationId.isEmpty()) {
            store.releaseReservation(reservationId);
        }
    }

    public void recordUsage(
            String actorId,
            String scopeId,
            Modality modality,
            int actualTokens,
            double actualCostUsd,
            String reservationId,
            Instant timestampUtc) {
        Instant ts = timestampUtc != null ? timestampUtc : clock.instant();
        store.recordUsage(
                actorId,
                scopeId,
                modality == null ? Modality.TEXT : modality,
                actualTokens,
                actualCostUsd,
                reservationId,
                ts);
    }
}
