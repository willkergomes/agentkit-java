package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.safety.GuardRejectionReason;
import io.github.willkergomes.agentkit.safety.RedactionResult;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.Objects;

/**
 * Optional Micrometer metrics helper emitting AgentKit safety and FinOps budget counters.
 * Never records raw secret or PII values as metric tags.
 */
public final class AgentKitMetrics {

    public static final String METRIC_REDACTIONS = "agentkit.safety.redactions";
    public static final String METRIC_REJECTIONS = "agentkit.safety.rejections";
    public static final String METRIC_DECISIONS = "agentkit.budget.decisions";
    public static final String METRIC_TOKENS = "agentkit.budget.tokens";

    private final MeterRegistry meterRegistry;

    /**
     * Creates a metrics helper bound to {@code meterRegistry}.
     */
    public AgentKitMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry =
                Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    public MeterRegistry meterRegistry() {
        return meterRegistry;
    }

    /**
     * Increments {@value #METRIC_REDACTIONS} tagged by redactor {@code kind}.
     */
    public void recordRedactions(RedactionResult result) {
        if (result == null) {
            return;
        }
        for (Map.Entry<String, Integer> entry : result.countsByKind().entrySet()) {
            int count = entry.getValue();
            if (count > 0) {
                meterRegistry.counter(METRIC_REDACTIONS, "kind", entry.getKey()).increment(count);
            }
        }
    }

    /**
     * Increments {@value #METRIC_REJECTIONS} tagged by rejection {@code reason}.
     */
    public void recordRejection(GuardRejectionReason reason) {
        Objects.requireNonNull(reason, "reason must not be null");
        meterRegistry.counter(METRIC_REJECTIONS, "reason", reason.name()).increment();
    }

    /**
     * Increments {@value #METRIC_DECISIONS} tagged by routing {@code action}.
     */
    public void recordBudgetDecision(RoutingAction action) {
        Objects.requireNonNull(action, "action must not be null");
        meterRegistry.counter(METRIC_DECISIONS, "action", action.name()).increment();
    }

    /**
     * Increments {@value #METRIC_TOKENS} tagged by {@code profile} and {@code direction}.
     */
    public void recordTokens(String profileId, int inputTokens, int outputTokens) {
        String safeProfile =
                (profileId == null || profileId.isBlank()) ? "unknown" : profileId;
        if (inputTokens > 0) {
            meterRegistry
                    .counter(METRIC_TOKENS, "profile", safeProfile, "direction", "input")
                    .increment(inputTokens);
        }
        if (outputTokens > 0) {
            meterRegistry
                    .counter(METRIC_TOKENS, "profile", safeProfile, "direction", "output")
                    .increment(outputTokens);
        }
    }

    /**
     * Records input (including cached) and output (including thinking) tokens from {@link ActualUsage}.
     */
    public void recordUsage(String profileId, ActualUsage usage) {
        if (usage == null) {
            return;
        }
        int input = Math.max(0, usage.inputTokens()) + Math.max(0, usage.cachedInputTokens());
        int output = Math.max(0, usage.outputTokens()) + Math.max(0, usage.thinkingTokens());
        recordTokens(profileId, input, output);
    }
}
