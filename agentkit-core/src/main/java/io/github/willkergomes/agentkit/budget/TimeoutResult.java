package io.github.willkergomes.agentkit.budget;

/**
 * Outcome of {@link TimeoutExecutor#run}.
 */
public record TimeoutResult<T>(T value, boolean timedOut, boolean usedFallback, long elapsedMs) {}
