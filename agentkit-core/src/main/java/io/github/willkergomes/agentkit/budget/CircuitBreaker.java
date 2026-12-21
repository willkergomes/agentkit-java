package io.github.willkergomes.agentkit.budget;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Persisted per-profile circuit breaker separating transient vs. fatal LLM provider errors.
 */
public final class CircuitBreaker {

    private final QuotaLedger ledger;
    private final CircuitBreakerConfig config;
    private final Clock clock;

    public CircuitBreaker(QuotaLedger ledger) {
        this(ledger, CircuitBreakerConfig.defaults(), Clock.systemUTC());
    }

    public CircuitBreaker(QuotaLedger ledger, CircuitBreakerConfig config, Clock clock) {
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public BreakerStatus getStatus(String profileId) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        BreakerStatus status = ledger.getBreaker(profileId);
        if (status == null) {
            return BreakerStatus.closed(profileId);
        }
        if (status.state() == CircuitState.OPEN && status.openedUntilUtc() != null) {
            Instant now = clock.instant();
            if (!now.isBefore(status.openedUntilUtc())) {
                BreakerStatus halfOpen =
                        new BreakerStatus(
                                profileId,
                                CircuitState.HALF_OPEN,
                                status.failureCount(),
                                status.lastErrorKind(),
                                null,
                                "Cooldown expired; probing half-open");
                ledger.saveBreaker(halfOpen);
                return halfOpen;
            }
        }
        return status;
    }

    public boolean isAvailable(String profileId) {
        return getStatus(profileId).state() != CircuitState.OPEN;
    }

    public BreakerStatus recordSuccess(String profileId) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        BreakerStatus closed = BreakerStatus.closed(profileId);
        ledger.saveBreaker(closed);
        return closed;
    }

    public BreakerStatus recordError(AccountProfile profile, ProviderError error) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(error, "error must not be null");

        Instant now = clock.instant();
        BreakerStatus current = getStatus(profile.profileId());
        ErrorKind kind = error.kind();

        // Client 4xx errors do not reflect provider health and never increment failures.
        if (kind == ErrorKind.INVALID_REQUEST) {
            return current;
        }

        int failures = current.failureCount() + 1;
        boolean wasHalfOpen = current.state() == CircuitState.HALF_OPEN;

        BreakerStatus next =
                switch (kind) {
                    case FATAL_QUOTA_DAILY -> {
                        Instant resetAt =
                                error.resetAtUtc() != null
                                        ? error.resetAtUtc()
                                        : QuotaWindows.nextDailyResetUtc(profile, now);
                        yield new BreakerStatus(
                                profile.profileId(),
                                CircuitState.OPEN,
                                failures,
                                kind,
                                resetAt,
                                "Daily quota exhausted: " + error.message());
                    }
                    case FATAL_SPEND_CAP -> {
                        Instant cooldownUntil = now.plus(config.spendCapCooldown());
                        Instant openedUntil =
                                (error.resetAtUtc() != null
                                                && error.resetAtUtc().isAfter(cooldownUntil))
                                        ? error.resetAtUtc()
                                        : cooldownUntil;
                        yield new BreakerStatus(
                                profile.profileId(),
                                CircuitState.OPEN,
                                failures,
                                kind,
                                openedUntil,
                                "Spend cap reached (fail-fast): " + error.message());
                    }
                    case AUTH_ERROR ->
                            new BreakerStatus(
                                    profile.profileId(),
                                    CircuitState.OPEN,
                                    failures,
                                    kind,
                                    now.plus(config.authErrorCooldown()),
                                    "Auth error: " + error.message());
                    case MODEL_NOT_FOUND ->
                            new BreakerStatus(
                                    profile.profileId(),
                                    CircuitState.OPEN,
                                    failures,
                                    kind,
                                    now.plus(config.modelNotFoundCooldown()),
                                    "Model not found: " + error.message());
                    case TRANSIENT_RATE_LIMIT -> {
                        boolean shouldOpen =
                                wasHalfOpen || failures >= config.transientFailureThreshold();
                        if (shouldOpen) {
                            double baseSec = toSeconds(config.baseCooldown());
                            double maxSec = toSeconds(config.maxCooldown());
                            double waitSec =
                                    error.retryAfterSec() != null
                                            ? error.retryAfterSec()
                                            : baseSec;
                            waitSec = Math.max(1.0, Math.min(waitSec, maxSec));
                            yield new BreakerStatus(
                                    profile.profileId(),
                                    CircuitState.OPEN,
                                    failures,
                                    kind,
                                    now.plusMillis(Math.round(waitSec * 1000.0)),
                                    String.format(
                                            "Transient rate limit cooldown (%.1fs): %s",
                                            waitSec, error.message()));
                        }
                        yield new BreakerStatus(
                                profile.profileId(),
                                CircuitState.CLOSED,
                                failures,
                                kind,
                                null,
                                "Transient rate limit ("
                                        + failures
                                        + "/"
                                        + config.transientFailureThreshold()
                                        + ")");
                    }
                    case PROVIDER_5XX, NETWORK -> {
                        if (wasHalfOpen || failures >= config.failureThreshold()) {
                            int exp = Math.max(0, failures - config.failureThreshold());
                            double baseSec = toSeconds(config.baseCooldown());
                            double maxSec = toSeconds(config.maxCooldown());
                            double cooldownSec = Math.min(baseSec * Math.pow(2.0, exp), maxSec);
                            if (error.retryAfterSec() != null && error.retryAfterSec() > 0.0) {
                                cooldownSec =
                                        Math.min(
                                                Math.max(cooldownSec, error.retryAfterSec()),
                                                maxSec);
                            }
                            yield new BreakerStatus(
                                    profile.profileId(),
                                    CircuitState.OPEN,
                                    failures,
                                    kind,
                                    now.plusMillis(Math.round(cooldownSec * 1000.0)),
                                    String.format(
                                            "%s breaker open (%.1fs): %s",
                                            kind, cooldownSec, error.message()));
                        }
                        yield new BreakerStatus(
                                profile.profileId(),
                                CircuitState.CLOSED,
                                failures,
                                kind,
                                null,
                                kind + " (" + failures + "/" + config.failureThreshold() + ")");
                    }
                    case INVALID_REQUEST -> current;
                };

        ledger.saveBreaker(next);
        return next;
    }

    private static double toSeconds(Duration d) {
        return d.toMillis() / 1000.0;
    }
}
