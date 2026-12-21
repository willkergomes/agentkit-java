package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Pre-flight token and worst-case cost estimate preserving uncalibrated raw counts for EWMA anti-drift.
 */
public record TokenEstimate(
        int inputTokens,
        int cachedInputTokens,
        int outputTokensP50,
        int outputTokensP90,
        int thinkingTokensP90,
        double estimatedCostUsd,
        int calibrationSamples,
        String estimationMethod,
        Integer rawInputTokens,
        Integer rawCachedInputTokens) {

    public TokenEstimate {
        Objects.requireNonNull(estimationMethod, "estimationMethod must not be null");
    }

    public int totalInputTokens() {
        return inputTokens + cachedInputTokens;
    }

    public int rawTotalInputTokens() {
        if (rawInputTokens != null || rawCachedInputTokens != null) {
            return (rawInputTokens != null ? rawInputTokens : 0)
                    + (rawCachedInputTokens != null ? rawCachedInputTokens : 0);
        }
        return totalInputTokens();
    }

    public int worstCaseTotalTokens() {
        return inputTokens + cachedInputTokens + outputTokensP90 + thinkingTokensP90;
    }
}
