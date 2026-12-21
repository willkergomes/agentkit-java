package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Objects;

/**
 * Per-actor sliding-window, daily, and scoped quota consumption.
 */
public record ActorUsageSnapshot(
        String actorId,
        int requestsLastMinute,
        int textRequestsToday,
        int multimodalRequestsToday,
        int multimodalRequestsInScope,
        int tokensToday,
        double spendTodayUsd,
        int reservedRequestsMinute,
        int reservedTextToday,
        int reservedMultimodalToday,
        int reservedMultimodalInScope,
        int reservedTokensToday,
        double reservedCostUsd,
        Instant oldestMinuteEventUtc) {

    public ActorUsageSnapshot {
        Objects.requireNonNull(actorId, "actorId must not be null");
    }
}
