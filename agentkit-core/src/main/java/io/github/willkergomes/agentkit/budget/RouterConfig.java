package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Immutable routing and admission-control configuration for {@link BudgetRouter}.
 */
public record RouterConfig(
        RateLimitPolicy rateLimitPolicy,
        Duration maxWait,
        boolean reserveOnAllow,
        Duration reservationTtl,
        boolean enableThinkingDowngrade,
        List<ThinkingLevel> thinkingFallbackOrder,
        Duration minInterval,
        boolean propagateGroupDailyQuota) {

    public static final RateLimitPolicy DEFAULT_RATE_LIMIT_POLICY =
            RateLimitPolicy.SAME_TIER_FALLBACK_THEN_WAIT;
    public static final Duration DEFAULT_MAX_WAIT = Duration.ofSeconds(30);
    public static final boolean DEFAULT_RESERVE_ON_ALLOW = true;
    public static final Duration DEFAULT_RESERVATION_TTL = Duration.ofSeconds(120);
    public static final boolean DEFAULT_ENABLE_THINKING_DOWNGRADE = true;
    public static final List<ThinkingLevel> DEFAULT_THINKING_FALLBACK_ORDER =
            List.of(
                    ThinkingLevel.HIGH,
                    ThinkingLevel.MEDIUM,
                    ThinkingLevel.LOW,
                    ThinkingLevel.NONE);
    public static final Duration DEFAULT_MIN_INTERVAL = Duration.ZERO;
    public static final boolean DEFAULT_PROPAGATE_GROUP_DAILY_QUOTA = true;

    public RouterConfig {
        Objects.requireNonNull(rateLimitPolicy, "rateLimitPolicy must not be null");
        Objects.requireNonNull(maxWait, "maxWait must not be null");
        Objects.requireNonNull(reservationTtl, "reservationTtl must not be null");
        Objects.requireNonNull(minInterval, "minInterval must not be null");
        if (maxWait.isNegative()) {
            throw new IllegalArgumentException("maxWait must not be negative");
        }
        if (minInterval.isNegative()) {
            throw new IllegalArgumentException("minInterval must not be negative");
        }
        thinkingFallbackOrder =
                thinkingFallbackOrder == null
                        ? DEFAULT_THINKING_FALLBACK_ORDER
                        : List.copyOf(thinkingFallbackOrder);
    }

    public static RouterConfig defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link RouterConfig}.
     */
    public static final class Builder {

        private RateLimitPolicy rateLimitPolicy = DEFAULT_RATE_LIMIT_POLICY;
        private Duration maxWait = DEFAULT_MAX_WAIT;
        private boolean reserveOnAllow = DEFAULT_RESERVE_ON_ALLOW;
        private Duration reservationTtl = DEFAULT_RESERVATION_TTL;
        private boolean enableThinkingDowngrade = DEFAULT_ENABLE_THINKING_DOWNGRADE;
        private List<ThinkingLevel> thinkingFallbackOrder = DEFAULT_THINKING_FALLBACK_ORDER;
        private Duration minInterval = DEFAULT_MIN_INTERVAL;
        private boolean propagateGroupDailyQuota = DEFAULT_PROPAGATE_GROUP_DAILY_QUOTA;

        private Builder() {}

        public Builder rateLimitPolicy(RateLimitPolicy rateLimitPolicy) {
            this.rateLimitPolicy = rateLimitPolicy;
            return this;
        }

        public Builder maxWait(Duration maxWait) {
            this.maxWait = maxWait;
            return this;
        }

        public Builder reserveOnAllow(boolean reserveOnAllow) {
            this.reserveOnAllow = reserveOnAllow;
            return this;
        }

        public Builder reservationTtl(Duration reservationTtl) {
            this.reservationTtl = reservationTtl;
            return this;
        }

        public Builder enableThinkingDowngrade(boolean enableThinkingDowngrade) {
            this.enableThinkingDowngrade = enableThinkingDowngrade;
            return this;
        }

        public Builder thinkingFallbackOrder(List<ThinkingLevel> thinkingFallbackOrder) {
            this.thinkingFallbackOrder = thinkingFallbackOrder;
            return this;
        }

        public Builder minInterval(Duration minInterval) {
            this.minInterval = minInterval;
            return this;
        }

        public Builder propagateGroupDailyQuota(boolean propagateGroupDailyQuota) {
            this.propagateGroupDailyQuota = propagateGroupDailyQuota;
            return this;
        }

        public RouterConfig build() {
            return new RouterConfig(
                    rateLimitPolicy,
                    maxWait,
                    reserveOnAllow,
                    reservationTtl,
                    enableThinkingDowngrade,
                    thinkingFallbackOrder,
                    minInterval,
                    propagateGroupDailyQuota);
        }
    }
}
