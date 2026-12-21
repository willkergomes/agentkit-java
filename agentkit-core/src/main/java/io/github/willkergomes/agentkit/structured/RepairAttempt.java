package io.github.willkergomes.agentkit.structured;

import java.util.List;
import java.util.Objects;

/**
 * Telemetry record for a single stateless repair attempt executed by {@link StructuredPipeline}.
 */
public record RepairAttempt(
        int attempt,
        RepairStage stage,
        List<String> errorsSent,
        String thinkingLevel,
        String model,
        int inputTokens,
        int outputTokens,
        int thinkingTokens,
        long latencyMs,
        boolean succeeded,
        String error) {

    public RepairAttempt {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be >= 1, got " + attempt);
        }
        Objects.requireNonNull(stage, "stage must not be null");
        errorsSent = errorsSent == null ? List.of() : List.copyOf(errorsSent);
        thinkingLevel = thinkingLevel == null ? "" : thinkingLevel;
        model = model == null ? "" : model;
        if (inputTokens < 0 || outputTokens < 0 || thinkingTokens < 0) {
            throw new IllegalArgumentException("Token counts must be >= 0");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be >= 0");
        }
        error = error == null ? "" : error;
    }
}
