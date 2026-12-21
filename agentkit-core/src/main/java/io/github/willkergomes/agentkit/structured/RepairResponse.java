package io.github.willkergomes.agentkit.structured;

/**
 * Model response and token/latency telemetry returned by {@link RepairClient} and {@link DraftModelClient}.
 */
public record RepairResponse(
        String rawText,
        String model,
        int inputTokens,
        int outputTokens,
        int thinkingTokens,
        long latencyMs) {

    public RepairResponse {
        rawText = rawText == null ? "" : rawText;
        model = model == null ? "" : model;
        if (inputTokens < 0 || outputTokens < 0 || thinkingTokens < 0) {
            throw new IllegalArgumentException("Token counts must be >= 0");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be >= 0");
        }
    }

    public RepairResponse(String rawText) {
        this(rawText, "", 0, 0, 0, 0L);
    }

    public RepairResponse(String rawText, String model, int inputTokens, int outputTokens) {
        this(rawText, model, inputTokens, outputTokens, 0, 0L);
    }
}
