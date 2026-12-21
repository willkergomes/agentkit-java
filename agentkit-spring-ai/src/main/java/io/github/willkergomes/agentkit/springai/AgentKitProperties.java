package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.budget.HeaderMode;
import io.github.willkergomes.agentkit.budget.RateLimitPolicy;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.structured.RepairConfig;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for AgentKit Spring AI auto-configuration under prefix {@code agentkit}.
 */
@ConfigurationProperties(prefix = "agentkit")
public class AgentKitProperties {

    private Safety safety = new Safety();
    private Budget budget = new Budget();
    private Structured structured = new Structured();

    public Safety getSafety() {
        return safety;
    }

    public void setSafety(Safety safety) {
        this.safety = safety != null ? safety : new Safety();
    }

    public Budget getBudget() {
        return budget;
    }

    public void setBudget(Budget budget) {
        this.budget = budget != null ? budget : new Budget();
    }

    public Structured getStructured() {
        return structured;
    }

    public void setStructured(Structured structured) {
        this.structured = structured != null ? structured : new Structured();
    }

    /**
     * Safety guardrail pillar properties ({@code agentkit.safety.*}).
     */
    public static class Safety {

        private boolean enabled = true;
        private int maxChars = GuardConfig.DEFAULT_MAX_CHARS;
        private int maxLines = GuardConfig.DEFAULT_MAX_LINES;
        private boolean allowEmpty = GuardConfig.DEFAULT_ALLOW_EMPTY;
        private int maxRepeatedCharRun = GuardConfig.DEFAULT_MAX_REPEATED_CHAR_RUN;
        private double maxDuplicateLineRatio = GuardConfig.DEFAULT_MAX_DUPLICATE_LINE_RATIO;
        private int minLinesForDuplicateCheck = GuardConfig.DEFAULT_MIN_LINES_FOR_DUPLICATE_CHECK;
        private boolean blockPromptInjection = GuardConfig.DEFAULT_BLOCK_PROMPT_INJECTION;
        private boolean redactPii = GuardConfig.DEFAULT_REDACT_PII;
        private boolean wrapUntrustedEnvelope = GuardConfig.DEFAULT_WRAP_UNTRUSTED_ENVELOPE;
        private String envelopeTag = GuardConfig.DEFAULT_ENVELOPE_TAG;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxChars() {
            return maxChars;
        }

        public void setMaxChars(int maxChars) {
            this.maxChars = maxChars;
        }

        public int getMaxLines() {
            return maxLines;
        }

        public void setMaxLines(int maxLines) {
            this.maxLines = maxLines;
        }

        public boolean isAllowEmpty() {
            return allowEmpty;
        }

        public void setAllowEmpty(boolean allowEmpty) {
            this.allowEmpty = allowEmpty;
        }

        public int getMaxRepeatedCharRun() {
            return maxRepeatedCharRun;
        }

        public void setMaxRepeatedCharRun(int maxRepeatedCharRun) {
            this.maxRepeatedCharRun = maxRepeatedCharRun;
        }

        public double getMaxDuplicateLineRatio() {
            return maxDuplicateLineRatio;
        }

        public void setMaxDuplicateLineRatio(double maxDuplicateLineRatio) {
            this.maxDuplicateLineRatio = maxDuplicateLineRatio;
        }

        public int getMinLinesForDuplicateCheck() {
            return minLinesForDuplicateCheck;
        }

        public void setMinLinesForDuplicateCheck(int minLinesForDuplicateCheck) {
            this.minLinesForDuplicateCheck = minLinesForDuplicateCheck;
        }

        public boolean isBlockPromptInjection() {
            return blockPromptInjection;
        }

        public void setBlockPromptInjection(boolean blockPromptInjection) {
            this.blockPromptInjection = blockPromptInjection;
        }

        public boolean isRedactPii() {
            return redactPii;
        }

        public void setRedactPii(boolean redactPii) {
            this.redactPii = redactPii;
        }

        public boolean isWrapUntrustedEnvelope() {
            return wrapUntrustedEnvelope;
        }

        public void setWrapUntrustedEnvelope(boolean wrapUntrustedEnvelope) {
            this.wrapUntrustedEnvelope = wrapUntrustedEnvelope;
        }

        public String getEnvelopeTag() {
            return envelopeTag;
        }

        public void setEnvelopeTag(String envelopeTag) {
            this.envelopeTag = envelopeTag;
        }

        public GuardConfig toGuardConfig() {
            return GuardConfig.builder()
                    .maxChars(maxChars)
                    .maxLines(maxLines)
                    .allowEmpty(allowEmpty)
                    .maxRepeatedCharRun(maxRepeatedCharRun)
                    .maxDuplicateLineRatio(maxDuplicateLineRatio)
                    .minLinesForDuplicateCheck(minLinesForDuplicateCheck)
                    .blockPromptInjection(blockPromptInjection)
                    .redactPii(redactPii)
                    .wrapUntrustedEnvelope(wrapUntrustedEnvelope)
                    .envelopeTag(envelopeTag)
                    .build();
        }
    }

    /**
     * FinOps budget pillar properties ({@code agentkit.budget.*}).
     */
    public static class Budget {

        private boolean enabled = false;
        private HeaderMode headerMode = HeaderMode.CONSERVATIVE;
        private RateLimitPolicy rateLimitPolicy = RouterConfig.DEFAULT_RATE_LIMIT_POLICY;
        private long maxWaitSeconds = RouterConfig.DEFAULT_MAX_WAIT.toSeconds();
        private boolean reserveOnAllow = RouterConfig.DEFAULT_RESERVE_ON_ALLOW;
        private long reservationTtlSeconds = RouterConfig.DEFAULT_RESERVATION_TTL.toSeconds();
        private boolean enableThinkingDowngrade = RouterConfig.DEFAULT_ENABLE_THINKING_DOWNGRADE;
        private long minIntervalMillis = RouterConfig.DEFAULT_MIN_INTERVAL.toMillis();
        private boolean propagateGroupDailyQuota = RouterConfig.DEFAULT_PROPAGATE_GROUP_DAILY_QUOTA;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public HeaderMode getHeaderMode() {
            return headerMode;
        }

        public void setHeaderMode(HeaderMode headerMode) {
            this.headerMode = headerMode != null ? headerMode : HeaderMode.CONSERVATIVE;
        }

        public RateLimitPolicy getRateLimitPolicy() {
            return rateLimitPolicy;
        }

        public void setRateLimitPolicy(RateLimitPolicy rateLimitPolicy) {
            this.rateLimitPolicy =
                    rateLimitPolicy != null
                            ? rateLimitPolicy
                            : RouterConfig.DEFAULT_RATE_LIMIT_POLICY;
        }

        public long getMaxWaitSeconds() {
            return maxWaitSeconds;
        }

        public void setMaxWaitSeconds(long maxWaitSeconds) {
            this.maxWaitSeconds = maxWaitSeconds;
        }

        public boolean isReserveOnAllow() {
            return reserveOnAllow;
        }

        public void setReserveOnAllow(boolean reserveOnAllow) {
            this.reserveOnAllow = reserveOnAllow;
        }

        public long getReservationTtlSeconds() {
            return reservationTtlSeconds;
        }

        public void setReservationTtlSeconds(long reservationTtlSeconds) {
            this.reservationTtlSeconds = reservationTtlSeconds;
        }

        public boolean isEnableThinkingDowngrade() {
            return enableThinkingDowngrade;
        }

        public void setEnableThinkingDowngrade(boolean enableThinkingDowngrade) {
            this.enableThinkingDowngrade = enableThinkingDowngrade;
        }

        public long getMinIntervalMillis() {
            return minIntervalMillis;
        }

        public void setMinIntervalMillis(long minIntervalMillis) {
            this.minIntervalMillis = minIntervalMillis;
        }

        public boolean isPropagateGroupDailyQuota() {
            return propagateGroupDailyQuota;
        }

        public void setPropagateGroupDailyQuota(boolean propagateGroupDailyQuota) {
            this.propagateGroupDailyQuota = propagateGroupDailyQuota;
        }

        public RouterConfig toRouterConfig() {
            return RouterConfig.builder()
                    .rateLimitPolicy(rateLimitPolicy)
                    .maxWait(Duration.ofSeconds(maxWaitSeconds))
                    .reserveOnAllow(reserveOnAllow)
                    .reservationTtl(Duration.ofSeconds(reservationTtlSeconds))
                    .enableThinkingDowngrade(enableThinkingDowngrade)
                    .minInterval(Duration.ofMillis(minIntervalMillis))
                    .propagateGroupDailyQuota(propagateGroupDailyQuota)
                    .build();
        }
    }

    /**
     * Structured output pillar properties ({@code agentkit.structured.*}).
     */
    public static class Structured {

        private boolean enabled = true;
        private int repairMaxAttempts = RepairConfig.DEFAULT_MAX_ATTEMPTS;
        private String repairThinkingLevel = RepairConfig.DEFAULT_THINKING_LEVEL;
        private int repairMaxRawExcerptChars = RepairConfig.DEFAULT_MAX_RAW_EXCERPT_CHARS;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRepairMaxAttempts() {
            return repairMaxAttempts;
        }

        public void setRepairMaxAttempts(int repairMaxAttempts) {
            this.repairMaxAttempts = repairMaxAttempts;
        }

        public String getRepairThinkingLevel() {
            return repairThinkingLevel;
        }

        public void setRepairThinkingLevel(String repairThinkingLevel) {
            this.repairThinkingLevel = repairThinkingLevel;
        }

        public int getRepairMaxRawExcerptChars() {
            return repairMaxRawExcerptChars;
        }

        public void setRepairMaxRawExcerptChars(int repairMaxRawExcerptChars) {
            this.repairMaxRawExcerptChars = repairMaxRawExcerptChars;
        }

        public RepairConfig toRepairConfig() {
            return RepairConfig.builder()
                    .maxAttempts(repairMaxAttempts)
                    .thinkingLevel(repairThinkingLevel)
                    .maxRawExcerptChars(repairMaxRawExcerptChars)
                    .build();
        }
    }
}
