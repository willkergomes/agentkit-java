package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Map;

/**
 * Normalized rate-limit metadata extracted from provider HTTP headers.
 */
public record RateLimitSnapshot(
        Integer remainingRequestsMinute,
        Integer remainingTokensMinute,
        Integer remainingRequestsDay,
        Integer remainingTokensDay,
        Double retryAfterSec,
        Instant resetAtUtc,
        Map<String, String> rawHeaders) {

    public RateLimitSnapshot {
        rawHeaders = rawHeaders == null ? Map.of() : Map.copyOf(rawHeaders);
    }

    public static RateLimitSnapshot empty() {
        return new RateLimitSnapshot(null, null, null, null, null, null, Map.of());
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link RateLimitSnapshot}.
     */
    public static final class Builder {

        private Integer remainingRequestsMinute;
        private Integer remainingTokensMinute;
        private Integer remainingRequestsDay;
        private Integer remainingTokensDay;
        private Double retryAfterSec;
        private Instant resetAtUtc;
        private Map<String, String> rawHeaders = Map.of();

        private Builder() {}

        public Builder remainingRequestsMinute(Integer remainingRequestsMinute) {
            this.remainingRequestsMinute = remainingRequestsMinute;
            return this;
        }

        public Builder remainingTokensMinute(Integer remainingTokensMinute) {
            this.remainingTokensMinute = remainingTokensMinute;
            return this;
        }

        public Builder remainingRequestsDay(Integer remainingRequestsDay) {
            this.remainingRequestsDay = remainingRequestsDay;
            return this;
        }

        public Builder remainingTokensDay(Integer remainingTokensDay) {
            this.remainingTokensDay = remainingTokensDay;
            return this;
        }

        public Builder retryAfterSec(Double retryAfterSec) {
            this.retryAfterSec = retryAfterSec;
            return this;
        }

        public Builder resetAtUtc(Instant resetAtUtc) {
            this.resetAtUtc = resetAtUtc;
            return this;
        }

        public Builder rawHeaders(Map<String, String> rawHeaders) {
            this.rawHeaders = rawHeaders;
            return this;
        }

        public RateLimitSnapshot build() {
            return new RateLimitSnapshot(
                    remainingRequestsMinute,
                    remainingTokensMinute,
                    remainingRequestsDay,
                    remainingTokensDay,
                    retryAfterSec,
                    resetAtUtc,
                    rawHeaders);
        }
    }
}
