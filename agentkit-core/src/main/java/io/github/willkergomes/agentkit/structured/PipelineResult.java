package io.github.willkergomes.agentkit.structured;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable result of executing {@link StructuredPipeline}.
 */
public record PipelineResult(
        boolean succeeded,
        Map<String, Object> payload,
        List<String> errors,
        List<RepairAttempt> repairAttempts,
        boolean repaired) {

    public PipelineResult {
        payload = payload == null ? null : Collections.unmodifiableMap(Normalizers.deepCopyMap(payload));
        errors = errors == null ? List.of() : List.copyOf(errors);
        repairAttempts = repairAttempts == null ? List.of() : List.copyOf(repairAttempts);
    }

    public int totalInputTokens() {
        return repairAttempts.stream().mapToInt(RepairAttempt::inputTokens).sum();
    }

    public int totalOutputTokens() {
        return repairAttempts.stream().mapToInt(RepairAttempt::outputTokens).sum();
    }

    public int totalThinkingTokens() {
        return repairAttempts.stream().mapToInt(RepairAttempt::thinkingTokens).sum();
    }
}
