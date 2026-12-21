package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable tunable thresholds and cooldowns for {@link CircuitBreaker}.
 */
public record CircuitBreakerConfig(
        int failureThreshold,
        int transientFailureThreshold,
        Duration baseCooldown,
        Duration maxCooldown,
        Duration spendCapCooldown,
        Duration authErrorCooldown,
        Duration modelNotFoundCooldown) {

    public static final int DEFAULT_FAILURE_THRESHOLD = 3;
    public static final int DEFAULT_TRANSIENT_FAILURE_THRESHOLD = 3;
    public static final Duration DEFAULT_BASE_COOLDOWN = Duration.ofSeconds(30);
    public static final Duration DEFAULT_MAX_COOLDOWN = Duration.ofSeconds(1_800);
    public static final Duration DEFAULT_SPEND_CAP_COOLDOWN = Duration.ofHours(24);
    public static final Duration DEFAULT_AUTH_ERROR_COOLDOWN = Duration.ofHours(6);
    public static final Duration DEFAULT_MODEL_NOT_FOUND_COOLDOWN = Duration.ofHours(24);

    public CircuitBreakerConfig {
        if (failureThreshold <= 0) {
            throw new IllegalArgumentException("failureThreshold must be > 0");
        }
        if (transientFailureThreshold <= 0) {
            throw new IllegalArgumentException("transientFailureThreshold must be > 0");
        }
        Objects.requireNonNull(baseCooldown, "baseCooldown must not be null");
        Objects.requireNonNull(maxCooldown, "maxCooldown must not be null");
        Objects.requireNonNull(spendCapCooldown, "spendCapCooldown must not be null");
        Objects.requireNonNull(authErrorCooldown, "authErrorCooldown must not be null");
        Objects.requireNonNull(modelNotFoundCooldown, "modelNotFoundCooldown must not be null");
    }

    public static CircuitBreakerConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link CircuitBreakerConfig}.
     */
    public static final class Builder {

        private int failureThreshold = DEFAULT_FAILURE_THRESHOLD;
        private int transientFailureThreshold = DEFAULT_TRANSIENT_FAILURE_THRESHOLD;
        private Duration baseCooldown = DEFAULT_BASE_COOLDOWN;
        private Duration maxCooldown = DEFAULT_MAX_COOLDOWN;
        private Duration spendCapCooldown = DEFAULT_SPEND_CAP_COOLDOWN;
        private Duration authErrorCooldown = DEFAULT_AUTH_ERROR_COOLDOWN;
        private Duration modelNotFoundCooldown = DEFAULT_MODEL_NOT_FOUND_COOLDOWN;

        private Builder() {}

        public Builder failureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
            return this;
        }

        public Builder transientFailureThreshold(int transientFailureThreshold) {
            this.transientFailureThreshold = transientFailureThreshold;
            return this;
        }

        public Builder baseCooldown(Duration baseCooldown) {
            this.baseCooldown = baseCooldown;
            return this;
        }

        public Builder maxCooldown(Duration maxCooldown) {
            this.maxCooldown = maxCooldown;
            return this;
        }

        public Builder spendCapCooldown(Duration spendCapCooldown) {
            this.spendCapCooldown = spendCapCooldown;
            return this;
        }

        public Builder authErrorCooldown(Duration authErrorCooldown) {
            this.authErrorCooldown = authErrorCooldown;
            return this;
        }

        public Builder modelNotFoundCooldown(Duration modelNotFoundCooldown) {
            this.modelNotFoundCooldown = modelNotFoundCooldown;
            return this;
        }

        public CircuitBreakerConfig build() {
            return new CircuitBreakerConfig(
                    failureThreshold,
                    transientFailureThreshold,
                    baseCooldown,
                    maxCooldown,
                    spendCapCooldown,
                    authErrorCooldown,
                    modelNotFoundCooldown);
        }
    }
}
