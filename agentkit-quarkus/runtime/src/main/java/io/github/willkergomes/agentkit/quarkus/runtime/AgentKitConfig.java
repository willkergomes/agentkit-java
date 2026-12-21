package io.github.willkergomes.agentkit.quarkus.runtime;

import io.github.willkergomes.agentkit.budget.HeaderMode;
import io.github.willkergomes.agentkit.budget.RateLimitPolicy;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.structured.RepairConfig;
import io.quarkus.runtime.annotations.ConfigGroup;
import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;

/**
 * Quarkus configuration mapping for AgentKit under prefix {@code agentkit}.
 */
@ConfigMapping(prefix = "agentkit")
@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)
public interface AgentKitConfig {

    /**
     * Safety guardrail pillar configuration ({@code agentkit.safety.*}).
     */
    SafetyConfig safety();

    /**
     * FinOps budget pillar configuration ({@code agentkit.budget.*}).
     */
    BudgetConfig budget();

    /**
     * Structured output pillar configuration ({@code agentkit.structured.*}).
     */
    StructuredConfig structured();

    /**
     * Safety guardrail configuration group.
     */
    @ConfigGroup
    interface SafetyConfig {

        /**
         * Enables default safety CDI beans ({@link GuardConfig}, {@code InputGuard}, and {@code AgentKitInputGuardrail}).
         */
        @WithDefault("true")
        boolean enabled();

        /**
         * Maximum permitted input length in characters.
         */
        @WithDefault("4000")
        int maxChars();

        /**
         * Maximum permitted input line count.
         */
        @WithDefault("80")
        int maxLines();

        /**
         * Whether empty or whitespace-only inputs are permitted.
         */
        @WithDefault("false")
        boolean allowEmpty();

        /**
         * Maximum permitted consecutive identical character run length.
         */
        @WithDefault("24")
        int maxRepeatedCharRun();

        /**
         * Maximum permitted ratio of duplicate non-empty lines in {@code (0.0, 1.0]}.
         */
        @WithDefault("0.7")
        double maxDuplicateLineRatio();

        /**
         * Minimum number of non-empty lines before duplicate line ratio is enforced.
         */
        @WithDefault("4")
        int minLinesForDuplicateCheck();

        /**
         * Whether detected prompt-injection signals reject the input.
         */
        @WithDefault("true")
        boolean blockPromptInjection();

        /**
         * Whether PII and secret redactors run on allowed input text.
         */
        @WithDefault("true")
        boolean redactPii();

        /**
         * Whether allowed text is wrapped inside a closing-tag-escaped XML envelope.
         */
        @WithDefault("true")
        boolean wrapUntrustedEnvelope();

        /**
         * XML tag name used for the untrusted-input envelope.
         */
        @WithDefault("untrusted_input")
        String envelopeTag();

        /**
         * Converts this configuration group into an immutable {@link GuardConfig}.
         */
        default GuardConfig toGuardConfig() {
            return GuardConfig.builder()
                    .maxChars(maxChars())
                    .maxLines(maxLines())
                    .allowEmpty(allowEmpty())
                    .maxRepeatedCharRun(maxRepeatedCharRun())
                    .maxDuplicateLineRatio(maxDuplicateLineRatio())
                    .minLinesForDuplicateCheck(minLinesForDuplicateCheck())
                    .blockPromptInjection(blockPromptInjection())
                    .redactPii(redactPii())
                    .wrapUntrustedEnvelope(wrapUntrustedEnvelope())
                    .envelopeTag(envelopeTag())
                    .build();
        }
    }

    /**
     * FinOps budget configuration group.
     */
    @ConfigGroup
    interface BudgetConfig {

        /**
         * Enables default FinOps budget CDI beans ({@code QuotaLedger}, {@code CircuitBreaker}, and {@link RouterConfig}).
         */
        @WithDefault("false")
        boolean enabled();

        /**
         * Strategy for reconciling provider HTTP rate-limit headers with local ledger counts.
         */
        @WithDefault("CONSERVATIVE")
        HeaderMode headerMode();

        /**
         * Routing policy applied when a profile hits minute-level rate limits.
         */
        @WithDefault("SAME_TIER_FALLBACK_THEN_WAIT")
        RateLimitPolicy rateLimitPolicy();

        /**
         * Maximum wait duration in seconds before returning {@code DENY}.
         */
        @WithDefault("30")
        long maxWaitSeconds();

        /**
         * Whether allowed decisions create pre-flight ledger reservations.
         */
        @WithDefault("true")
        boolean reserveOnAllow();

        /**
         * Reservation TTL in seconds before expired reservations are cleaned up.
         */
        @WithDefault("120")
        long reservationTtlSeconds();

        /**
         * Whether the router may downgrade thinking level when pressure rises.
         */
        @WithDefault("true")
        boolean enableThinkingDowngrade();

        /**
         * Minimum spacing between outbound provider calls in milliseconds.
         */
        @WithDefault("0")
        long minIntervalMillis();

        /**
         * Whether exhausted daily quotas propagate across profiles sharing a quota group.
         */
        @WithDefault("true")
        boolean propagateGroupDailyQuota();

        /**
         * Converts this configuration group into an immutable {@link RouterConfig}.
         */
        default RouterConfig toRouterConfig() {
            return RouterConfig.builder()
                    .rateLimitPolicy(rateLimitPolicy())
                    .maxWait(Duration.ofSeconds(maxWaitSeconds()))
                    .reserveOnAllow(reserveOnAllow())
                    .reservationTtl(Duration.ofSeconds(reservationTtlSeconds()))
                    .enableThinkingDowngrade(enableThinkingDowngrade())
                    .minInterval(Duration.ofMillis(minIntervalMillis()))
                    .propagateGroupDailyQuota(propagateGroupDailyQuota())
                    .build();
        }
    }

    /**
     * Structured output configuration group.
     */
    @ConfigGroup
    interface StructuredConfig {

        /**
         * Enables default structured output CDI beans ({@code JsonCodec} and {@link RepairConfig}).
         */
        @WithDefault("true")
        boolean enabled();

        /**
         * Maximum number of stateless targeted repair attempts.
         */
        @WithDefault("2")
        int repairMaxAttempts();

        /**
         * Thinking level identifier passed to {@code RepairClient}.
         */
        @WithDefault("LOW")
        String repairThinkingLevel();

        /**
         * Maximum characters from raw malformed output embedded in repair prompts.
         */
        @WithDefault("1500")
        int repairMaxRawExcerptChars();

        /**
         * Converts this configuration group into an immutable {@link RepairConfig}.
         */
        default RepairConfig toRepairConfig() {
            return RepairConfig.builder()
                    .maxAttempts(repairMaxAttempts())
                    .thinkingLevel(repairThinkingLevel())
                    .maxRawExcerptChars(repairMaxRawExcerptChars())
                    .build();
        }
    }
}
