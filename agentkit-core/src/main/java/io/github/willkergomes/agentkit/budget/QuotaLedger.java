package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.time.Instant;

/**
 * SPI for durable quota, reservation, calibration, header snapshot, and circuit breaker storage.
 */
public interface QuotaLedger {

    HeaderMode headerMode();

    UsageSnapshot getUsage(AccountProfile profile, Instant nowUtc);

    String reserve(
            AccountProfile profile, TokenEstimate estimate, Duration ttl, Instant nowUtc);

    void releaseReservation(String reservationId);

    void recordCall(
            AccountProfile profile,
            CallSpec spec,
            TokenEstimate estimate,
            ActualUsage usage,
            RateLimitSnapshot rateLimits,
            String reservationId);

    CalibrationStats getCalibration(
            String provider, String model, String taskType, ThinkingLevel thinkingLevel);

    void reconcileHeaders(
            AccountProfile profile, RateLimitSnapshot rateLimits, Instant nowUtc);

    BreakerStatus getBreaker(String profileId);

    void saveBreaker(BreakerStatus status);

    int prune(Duration retain, Instant nowUtc);
}
