package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Objects;

/**
 * Actual token, cost, and latency telemetry recorded after a completed LLM call.
 */
public record ActualUsage(
        int inputTokens,
        int outputTokens,
        int cachedInputTokens,
        int thinkingTokens,
        double costUsd,
        long latencyMs,
        Instant timestampUtc) {

    public ActualUsage {
        Objects.requireNonNull(timestampUtc, "timestampUtc must not be null");
    }

    public int totalTokens() {
        return inputTokens + cachedInputTokens + outputTokens + thinkingTokens;
    }

    public static Builder builder(int inputTokens, int outputTokens, Instant timestampUtc) {
        return new Builder(inputTokens, outputTokens, timestampUtc);
    }

    /**
     * Fluent builder for {@link ActualUsage}.
     */
    public static final class Builder {

        private final int inputTokens;
        private final int outputTokens;
        private int cachedInputTokens = 0;
        private int thinkingTokens = 0;
        private double costUsd = 0.0;
        private long latencyMs = 0L;
        private final Instant timestampUtc;

        private Builder(int inputTokens, int outputTokens, Instant timestampUtc) {
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.timestampUtc = timestampUtc;
        }

        public Builder cachedInputTokens(int cachedInputTokens) {
            this.cachedInputTokens = cachedInputTokens;
            return this;
        }

        public Builder thinkingTokens(int thinkingTokens) {
            this.thinkingTokens = thinkingTokens;
            return this;
        }

        public Builder costUsd(double costUsd) {
            this.costUsd = costUsd;
            return this;
        }

        public Builder latencyMs(long latencyMs) {
            this.latencyMs = latencyMs;
            return this;
        }

        public ActualUsage build() {
            return new ActualUsage(
                    inputTokens,
                    outputTokens,
                    cachedInputTokens,
                    thinkingTokens,
                    costUsd,
                    latencyMs,
                    timestampUtc);
        }
    }
}
