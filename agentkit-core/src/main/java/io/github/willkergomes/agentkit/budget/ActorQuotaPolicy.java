package io.github.willkergomes.agentkit.budget;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * Per-plan quota policy enforced before provider-level routing.
 */
public record ActorQuotaPolicy(
        String planId,
        boolean unlimited,
        Integer requestsPerMinute,
        Integer textRequestsPerDay,
        Integer multimodalRequestsPerDay,
        Integer multimodalRequestsPerScope,
        Integer estimatedTokensPerDay,
        Double dailyBudgetUsd,
        ZoneId quotaResetTz) {

    public ActorQuotaPolicy {
        Objects.requireNonNull(planId, "planId must not be null");
        quotaResetTz = quotaResetTz == null ? ZoneOffset.UTC : quotaResetTz;
    }

    public static Builder builder(String planId) {
        return new Builder(planId);
    }

    /**
     * Fluent builder for {@link ActorQuotaPolicy}.
     */
    public static final class Builder {

        private final String planId;
        private boolean unlimited = false;
        private Integer requestsPerMinute;
        private Integer textRequestsPerDay;
        private Integer multimodalRequestsPerDay;
        private Integer multimodalRequestsPerScope;
        private Integer estimatedTokensPerDay;
        private Double dailyBudgetUsd;
        private ZoneId quotaResetTz = ZoneOffset.UTC;

        private Builder(String planId) {
            this.planId = planId;
        }

        public Builder unlimited(boolean unlimited) {
            this.unlimited = unlimited;
            return this;
        }

        public Builder requestsPerMinute(Integer requestsPerMinute) {
            this.requestsPerMinute = requestsPerMinute;
            return this;
        }

        public Builder textRequestsPerDay(Integer textRequestsPerDay) {
            this.textRequestsPerDay = textRequestsPerDay;
            return this;
        }

        public Builder multimodalRequestsPerDay(Integer multimodalRequestsPerDay) {
            this.multimodalRequestsPerDay = multimodalRequestsPerDay;
            return this;
        }

        public Builder multimodalRequestsPerScope(Integer multimodalRequestsPerScope) {
            this.multimodalRequestsPerScope = multimodalRequestsPerScope;
            return this;
        }

        public Builder estimatedTokensPerDay(Integer estimatedTokensPerDay) {
            this.estimatedTokensPerDay = estimatedTokensPerDay;
            return this;
        }

        public Builder dailyBudgetUsd(Double dailyBudgetUsd) {
            this.dailyBudgetUsd = dailyBudgetUsd;
            return this;
        }

        public Builder quotaResetTz(ZoneId quotaResetTz) {
            this.quotaResetTz = quotaResetTz;
            return this;
        }

        public ActorQuotaPolicy build() {
            return new ActorQuotaPolicy(
                    planId,
                    unlimited,
                    requestsPerMinute,
                    textRequestsPerDay,
                    multimodalRequestsPerDay,
                    multimodalRequestsPerScope,
                    estimatedTokensPerDay,
                    dailyBudgetUsd,
                    quotaResetTz);
        }
    }
}
