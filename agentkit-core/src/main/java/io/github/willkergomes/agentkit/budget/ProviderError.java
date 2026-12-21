package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Objects;

/**
 * Canonical representation of an HTTP, transport, or provider error.
 */
public record ProviderError(
        ErrorKind kind,
        String message,
        Integer statusCode,
        Double retryAfterSec,
        Instant resetAtUtc,
        String providerCode,
        RateLimitSnapshot rateLimits) {

    public ProviderError {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(message, "message must not be null");
    }

    public static ProviderError of(ErrorKind kind, String message) {
        return new ProviderError(kind, message, null, null, null, null, null);
    }

    public static Builder builder(ErrorKind kind, String message) {
        return new Builder(kind, message);
    }

    /**
     * Fluent builder for {@link ProviderError}.
     */
    public static final class Builder {

        private final ErrorKind kind;
        private final String message;
        private Integer statusCode;
        private Double retryAfterSec;
        private Instant resetAtUtc;
        private String providerCode;
        private RateLimitSnapshot rateLimits;

        private Builder(ErrorKind kind, String message) {
            this.kind = kind;
            this.message = message;
        }

        public Builder statusCode(Integer statusCode) {
            this.statusCode = statusCode;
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

        public Builder providerCode(String providerCode) {
            this.providerCode = providerCode;
            return this;
        }

        public Builder rateLimits(RateLimitSnapshot rateLimits) {
            this.rateLimits = rateLimits;
            return this;
        }

        public ProviderError build() {
            return new ProviderError(
                    kind, message, statusCode, retryAfterSec, resetAtUtc, providerCode,
                    rateLimits);
        }
    }
}
