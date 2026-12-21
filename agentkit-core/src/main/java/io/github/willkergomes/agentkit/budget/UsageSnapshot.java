package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Objects;

/**
 * Current sliding-window and budget consumption for an {@link AccountProfile} or quota group.
 */
public record UsageSnapshot(
        String profileId,
        int requestsLastMinute,
        int tokensLastMinute,
        int requestsToday,
        int tokensToday,
        double spendTodayUsd,
        double spendMonthUsd,
        int reservedRequestsMinute,
        int reservedTokensMinute,
        double reservedCostUsd,
        Instant oldestMinuteEventUtc,
        Integer headerRemainingRpm,
        Integer headerRemainingTpm,
        Integer headerRemainingRpd,
        Integer headerRemainingTpd,
        Instant headerResetAtUtc) {

    public UsageSnapshot {
        Objects.requireNonNull(profileId, "profileId must not be null");
    }
}
