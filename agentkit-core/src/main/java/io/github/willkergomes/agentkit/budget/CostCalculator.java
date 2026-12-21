package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Pure USD cost calculator using an {@link AccountProfile}'s per-1M-token rates.
 */
public final class CostCalculator {

    private CostCalculator() {}

    public static double computeCostUsd(
            AccountProfile profile,
            int inputTokens,
            int cachedInputTokens,
            int outputTokens,
            int thinkingTokens) {
        Objects.requireNonNull(profile, "profile must not be null");
        return (Math.max(0, inputTokens) / 1_000_000.0) * profile.inputCostPer1m()
                + (Math.max(0, cachedInputTokens) / 1_000_000.0) * profile.cachedInputCostPer1m()
                + (Math.max(0, outputTokens) / 1_000_000.0) * profile.outputCostPer1m()
                + (Math.max(0, thinkingTokens) / 1_000_000.0)
                        * profile.effectiveThinkingCostPer1m();
    }
}
