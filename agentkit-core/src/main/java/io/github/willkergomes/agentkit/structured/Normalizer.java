package io.github.willkergomes.agentkit.structured;

import java.util.Map;

/**
 * Deterministic zero-token payload normalizer that transforms a JSON object map without mutating caller inputs.
 */
@FunctionalInterface
public interface Normalizer {

    /**
     * Normalizes the given payload and returns a new map.
     */
    Map<String, Object> normalize(Map<String, Object> payload);
}
