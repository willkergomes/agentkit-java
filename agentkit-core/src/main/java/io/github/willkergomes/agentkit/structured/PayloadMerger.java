package io.github.willkergomes.agentkit.structured;

import java.util.Map;
import java.util.Set;

/**
 * Service provider interface for merging model delta payloads onto a base draft while protecting immutable fields.
 */
@FunctionalInterface
public interface PayloadMerger {

    /**
     * Merges {@code delta} onto {@code base} and restores any {@code protectedKeys} present in {@code base}.
     */
    Map<String, Object> merge(
            Map<String, Object> base, Map<String, Object> delta, Set<String> protectedKeys);
}
