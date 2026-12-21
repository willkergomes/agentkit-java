package io.github.willkergomes.agentkit.structured;

import java.util.Map;

/**
 * Deterministic zero-token domain verifier validating normalized payloads before acceptance or repair.
 */
@FunctionalInterface
public interface Verifier {

    /**
     * Verifies the payload and returns a {@link VerificationResult}.
     */
    VerificationResult verify(Map<String, Object> payload);
}
