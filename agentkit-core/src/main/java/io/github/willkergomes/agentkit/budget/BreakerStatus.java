package io.github.willkergomes.agentkit.budget;

import java.time.Instant;
import java.util.Objects;

/**
 * Persisted circuit breaker state for an {@link AccountProfile}.
 */
public record BreakerStatus(
        String profileId,
        CircuitState state,
        int failureCount,
        ErrorKind lastErrorKind,
        Instant openedUntilUtc,
        String reason) {

    public BreakerStatus {
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(state, "state must not be null");
        reason = reason == null ? "" : reason;
    }

    public static BreakerStatus closed(String profileId) {
        return new BreakerStatus(profileId, CircuitState.CLOSED, 0, null, null, "");
    }
}
