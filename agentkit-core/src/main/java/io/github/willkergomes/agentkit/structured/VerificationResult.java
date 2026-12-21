package io.github.willkergomes.agentkit.structured;

import java.util.List;

/**
 * Immutable verification outcome containing validity status and deterministic error messages.
 */
public record VerificationResult(boolean valid, List<String> errors) {

    public VerificationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
        if (!valid && errors.isEmpty()) {
            errors = List.of("Verification failed");
        }
    }

    public static VerificationResult ok() {
        return new VerificationResult(true, List.of());
    }

    public static VerificationResult fail(String... errors) {
        return new VerificationResult(false, errors == null ? List.of() : List.of(errors));
    }

    public static VerificationResult fail(List<String> errors) {
        return new VerificationResult(false, errors);
    }
}
