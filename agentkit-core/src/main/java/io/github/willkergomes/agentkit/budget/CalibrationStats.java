package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Rolling estimated-vs-actual statistics used to self-calibrate future estimates.
 */
public record CalibrationStats(
        String provider,
        String model,
        String taskType,
        ThinkingLevel thinkingLevel,
        int sampleCount,
        double inputRatioEwma,
        int outputTokensP50,
        int outputTokensP90,
        int thinkingTokensP50,
        int thinkingTokensP90) {

    public CalibrationStats {
        Objects.requireNonNull(provider, "provider must not be null");
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(taskType, "taskType must not be null");
        Objects.requireNonNull(thinkingLevel, "thinkingLevel must not be null");
    }
}
