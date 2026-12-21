package io.github.willkergomes.agentkit.budget;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable configuration for a single {@code (provider, account, model, tier)} execution target.
 */
public record AccountProfile(
        String profileId,
        String provider,
        String accountId,
        String model,
        Tier tier,
        int priority,
        int contextWindow,
        int maxOutputTokens,
        Integer rpm,
        Integer tpm,
        Integer rpd,
        Integer tpd,
        Double dailyBudgetUsd,
        Double monthlyBudgetUsd,
        double safetyMargin,
        double inputCostPer1m,
        double outputCostPer1m,
        double cachedInputCostPer1m,
        Double thinkingCostPer1m,
        boolean supportsVision,
        boolean supportsVideo,
        boolean supportsThinking,
        boolean supportsBatchApi,
        ZoneId quotaResetTz,
        DailyWindowMode dailyWindowMode,
        Map<Modality, Integer> modalityPriorities,
        String quotaGroupId,
        boolean enabled) {

    public AccountProfile {
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(provider, "provider must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(tier, "tier must not be null");
        if (Double.isNaN(safetyMargin) || safetyMargin <= 0.0 || safetyMargin > 1.0) {
            throw new IllegalArgumentException(
                    "safetyMargin must be in (0.0, 1.0], got " + safetyMargin);
        }
        if (contextWindow <= 0) {
            throw new IllegalArgumentException(
                    "contextWindow must be positive, got " + contextWindow);
        }
        if (maxOutputTokens <= 0) {
            throw new IllegalArgumentException(
                    "maxOutputTokens must be positive, got " + maxOutputTokens);
        }
        quotaResetTz = quotaResetTz == null ? ZoneOffset.UTC : quotaResetTz;
        dailyWindowMode =
                dailyWindowMode == null ? DailyWindowMode.CALENDAR_DAY : dailyWindowMode;
        modalityPriorities =
                modalityPriorities == null ? Map.of() : Map.copyOf(modalityPriorities);
    }

    public int priorityFor(Modality modality) {
        return modalityPriorities.getOrDefault(modality, priority);
    }

    public double effectiveThinkingCostPer1m() {
        return thinkingCostPer1m == null ? outputCostPer1m : thinkingCostPer1m;
    }

    public static Builder builder(
            String profileId, String provider, String accountId, String model, Tier tier) {
        return new Builder(profileId, provider, accountId, model, tier);
    }

    public Builder toBuilder() {
        Builder b = new Builder(profileId, provider, accountId, model, tier);
        b.priority = priority;
        b.contextWindow = contextWindow;
        b.maxOutputTokens = maxOutputTokens;
        b.rpm = rpm;
        b.tpm = tpm;
        b.rpd = rpd;
        b.tpd = tpd;
        b.dailyBudgetUsd = dailyBudgetUsd;
        b.monthlyBudgetUsd = monthlyBudgetUsd;
        b.safetyMargin = safetyMargin;
        b.inputCostPer1m = inputCostPer1m;
        b.outputCostPer1m = outputCostPer1m;
        b.cachedInputCostPer1m = cachedInputCostPer1m;
        b.thinkingCostPer1m = thinkingCostPer1m;
        b.supportsVision = supportsVision;
        b.supportsVideo = supportsVideo;
        b.supportsThinking = supportsThinking;
        b.supportsBatchApi = supportsBatchApi;
        b.quotaResetTz = quotaResetTz;
        b.dailyWindowMode = dailyWindowMode;
        b.modalityPriorities = modalityPriorities;
        b.quotaGroupId = quotaGroupId;
        b.enabled = enabled;
        return b;
    }

    /**
     * Fluent builder for {@link AccountProfile}.
     */
    public static final class Builder {

        private final String profileId;
        private final String provider;
        private final String accountId;
        private final String model;
        private final Tier tier;
        private int priority = 0;
        private int contextWindow = 128_000;
        private int maxOutputTokens = 8_192;
        private Integer rpm;
        private Integer tpm;
        private Integer rpd;
        private Integer tpd;
        private Double dailyBudgetUsd;
        private Double monthlyBudgetUsd;
        private double safetyMargin = 0.85;
        private double inputCostPer1m = 0.0;
        private double outputCostPer1m = 0.0;
        private double cachedInputCostPer1m = 0.0;
        private Double thinkingCostPer1m;
        private boolean supportsVision = false;
        private boolean supportsVideo = false;
        private boolean supportsThinking = false;
        private boolean supportsBatchApi = false;
        private ZoneId quotaResetTz = ZoneOffset.UTC;
        private DailyWindowMode dailyWindowMode = DailyWindowMode.CALENDAR_DAY;
        private Map<Modality, Integer> modalityPriorities = Map.of();
        private String quotaGroupId;
        private boolean enabled = true;

        private Builder(
                String profileId, String provider, String accountId, String model, Tier tier) {
            this.profileId = profileId;
            this.provider = provider;
            this.accountId = accountId;
            this.model = model;
            this.tier = tier;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        public Builder contextWindow(int contextWindow) {
            this.contextWindow = contextWindow;
            return this;
        }

        public Builder maxOutputTokens(int maxOutputTokens) {
            this.maxOutputTokens = maxOutputTokens;
            return this;
        }

        public Builder rpm(Integer rpm) {
            this.rpm = rpm;
            return this;
        }

        public Builder tpm(Integer tpm) {
            this.tpm = tpm;
            return this;
        }

        public Builder rpd(Integer rpd) {
            this.rpd = rpd;
            return this;
        }

        public Builder tpd(Integer tpd) {
            this.tpd = tpd;
            return this;
        }

        public Builder dailyBudgetUsd(Double dailyBudgetUsd) {
            this.dailyBudgetUsd = dailyBudgetUsd;
            return this;
        }

        public Builder monthlyBudgetUsd(Double monthlyBudgetUsd) {
            this.monthlyBudgetUsd = monthlyBudgetUsd;
            return this;
        }

        public Builder safetyMargin(double safetyMargin) {
            this.safetyMargin = safetyMargin;
            return this;
        }

        public Builder inputCostPer1m(double inputCostPer1m) {
            this.inputCostPer1m = inputCostPer1m;
            return this;
        }

        public Builder outputCostPer1m(double outputCostPer1m) {
            this.outputCostPer1m = outputCostPer1m;
            return this;
        }

        public Builder cachedInputCostPer1m(double cachedInputCostPer1m) {
            this.cachedInputCostPer1m = cachedInputCostPer1m;
            return this;
        }

        public Builder thinkingCostPer1m(Double thinkingCostPer1m) {
            this.thinkingCostPer1m = thinkingCostPer1m;
            return this;
        }

        public Builder supportsVision(boolean supportsVision) {
            this.supportsVision = supportsVision;
            return this;
        }

        public Builder supportsVideo(boolean supportsVideo) {
            this.supportsVideo = supportsVideo;
            return this;
        }

        public Builder supportsThinking(boolean supportsThinking) {
            this.supportsThinking = supportsThinking;
            return this;
        }

        public Builder supportsBatchApi(boolean supportsBatchApi) {
            this.supportsBatchApi = supportsBatchApi;
            return this;
        }

        public Builder quotaResetTz(ZoneId quotaResetTz) {
            this.quotaResetTz = quotaResetTz;
            return this;
        }

        public Builder dailyWindowMode(DailyWindowMode dailyWindowMode) {
            this.dailyWindowMode = dailyWindowMode;
            return this;
        }

        public Builder modalityPriorities(Map<Modality, Integer> modalityPriorities) {
            this.modalityPriorities = modalityPriorities;
            return this;
        }

        public Builder quotaGroupId(String quotaGroupId) {
            this.quotaGroupId = quotaGroupId;
            return this;
        }

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public AccountProfile build() {
            return new AccountProfile(
                    profileId,
                    provider,
                    accountId,
                    model,
                    tier,
                    priority,
                    contextWindow,
                    maxOutputTokens,
                    rpm,
                    tpm,
                    rpd,
                    tpd,
                    dailyBudgetUsd,
                    monthlyBudgetUsd,
                    safetyMargin,
                    inputCostPer1m,
                    outputCostPer1m,
                    cachedInputCostPer1m,
                    thinkingCostPer1m,
                    supportsVision,
                    supportsVideo,
                    supportsThinking,
                    supportsBatchApi,
                    quotaResetTz,
                    dailyWindowMode,
                    modalityPriorities,
                    quotaGroupId,
                    enabled);
        }
    }
}
