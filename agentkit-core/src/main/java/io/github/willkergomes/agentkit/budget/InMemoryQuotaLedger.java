package io.github.willkergomes.agentkit.budget;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, Virtual-Thread-friendly in-memory {@link QuotaLedger} implementation.
 */
public final class InMemoryQuotaLedger implements QuotaLedger {

    public static final double DEFAULT_EWMA_ALPHA = 0.2;
    public static final int DEFAULT_CALIBRATION_WINDOW = 200;
    public static final Duration DEFAULT_HEADER_TTL = Duration.ofSeconds(90);

    private final ReentrantLock lock = new ReentrantLock();
    private final Clock clock;
    private final HeaderMode headerMode;
    private final double ewmaAlpha;
    private final int calibrationWindow;
    private final Duration headerTtl;

    private final List<CallEvent> callEvents = new ArrayList<>();
    private final Map<String, Reservation> reservations = new LinkedHashMap<>();
    private final Map<CalibrationKey, CalibrationStats> calibrations = new HashMap<>();
    private final Map<String, BreakerStatus> breakers = new HashMap<>();
    private final Map<String, HeaderSnapshot> headers = new HashMap<>();

    public InMemoryQuotaLedger() {
        this(Clock.systemUTC(), HeaderMode.CONSERVATIVE, DEFAULT_EWMA_ALPHA,
                DEFAULT_CALIBRATION_WINDOW, DEFAULT_HEADER_TTL);
    }

    public InMemoryQuotaLedger(Clock clock, HeaderMode headerMode) {
        this(clock, headerMode, DEFAULT_EWMA_ALPHA, DEFAULT_CALIBRATION_WINDOW, DEFAULT_HEADER_TTL);
    }

    public InMemoryQuotaLedger(
            Clock clock, HeaderMode headerMode, double ewmaAlpha, int calibrationWindow, Duration headerTtl) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.headerMode = Objects.requireNonNull(headerMode, "headerMode must not be null");
        if (Double.isNaN(ewmaAlpha) || ewmaAlpha <= 0.0 || ewmaAlpha > 1.0) {
            throw new IllegalArgumentException("ewmaAlpha must be in (0.0, 1.0], got " + ewmaAlpha);
        }
        if (calibrationWindow <= 0) {
            throw new IllegalArgumentException("calibrationWindow must be positive, got " + calibrationWindow);
        }
        this.ewmaAlpha = ewmaAlpha;
        this.calibrationWindow = calibrationWindow;
        this.headerTtl = Objects.requireNonNull(headerTtl, "headerTtl must not be null");
    }

    @Override
    public HeaderMode headerMode() {
        return headerMode;
    }

    @Override
    public UsageSnapshot getUsage(AccountProfile profile, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Instant minuteStart = now.minusSeconds(60);
        Instant dayStart = QuotaWindows.dayStartUtc(profile, now);
        Instant monthStart = QuotaWindows.monthStartUtc(profile, now);

        lock.lock();
        try {
            int reqMin = 0;
            int tokMin = 0;
            int reqDay = 0;
            int tokDay = 0;
            double spendDay = 0.0;
            double spendMonth = 0.0;
            Instant oldestMin = null;

            for (CallEvent ev : callEvents) {
                if (!matchesScope(ev.profileId(), ev.quotaGroupId(), profile)) {
                    continue;
                }
                Instant ts = ev.timestampUtc();
                int totalTok = ev.totalTokens();
                if (!ts.isBefore(minuteStart)) {
                    reqMin++;
                    tokMin += totalTok;
                    if (oldestMin == null || ts.isBefore(oldestMin)) {
                        oldestMin = ts;
                    }
                }
                if (!ts.isBefore(dayStart)) {
                    reqDay++;
                    tokDay += totalTok;
                    spendDay += ev.costUsd();
                }
                if (!ts.isBefore(monthStart)) {
                    spendMonth += ev.costUsd();
                }
            }

            int resReqs = 0;
            int resToks = 0;
            double resCost = 0.0;
            for (Reservation res : reservations.values()) {
                if (!res.expiresAtUtc().isAfter(now)
                        || !matchesScope(res.profileId(), res.quotaGroupId(), profile)) {
                    continue;
                }
                resReqs++;
                resToks += res.reservedTokens();
                resCost += res.reservedCostUsd();
            }

            Integer hdrRpm = null;
            Integer hdrTpm = null;
            Integer hdrRpd = null;
            Integer hdrTpd = null;
            Instant hdrReset = null;
            if (headerMode != HeaderMode.IGNORE) {
                HeaderSnapshot hdr = headers.get(profile.profileId());
                if (hdr != null && isHeaderValid(hdr, now)) {
                    hdrRpm = hdr.remainingRpm();
                    hdrTpm = hdr.remainingTpm();
                    hdrRpd = hdr.remainingRpd();
                    hdrTpd = hdr.remainingTpd();
                    hdrReset = hdr.resetAtUtc();
                }
            }

            return new UsageSnapshot(
                    profile.profileId(), reqMin, tokMin, reqDay, tokDay, spendDay, spendMonth,
                    resReqs, resToks, resCost, oldestMin, hdrRpm, hdrTpm, hdrRpd, hdrTpd, hdrReset);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public String reserve(AccountProfile profile, TokenEstimate estimate, Duration ttl, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(estimate, "estimate must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Duration effectiveTtl = (ttl == null || ttl.compareTo(Duration.ofSeconds(1)) < 0)
                ? Duration.ofSeconds(1)
                : ttl;
        String reservationId = UUID.randomUUID().toString();

        lock.lock();
        try {
            cleanupExpiredReservationsLocked(now);
            reservations.put(reservationId, new Reservation(
                    reservationId, profile.profileId(), profile.quotaGroupId(),
                    estimate.worstCaseTotalTokens(), estimate.estimatedCostUsd(), now.plus(effectiveTtl)));
            return reservationId;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void releaseReservation(String reservationId) {
        if (reservationId == null || reservationId.isEmpty()) {
            return;
        }
        lock.lock();
        try {
            reservations.remove(reservationId);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void recordCall(
            AccountProfile profile,
            CallSpec spec,
            TokenEstimate estimate,
            ActualUsage usage,
            RateLimitSnapshot rateLimits,
            String reservationId) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(estimate, "estimate must not be null");
        Objects.requireNonNull(usage, "usage must not be null");

        lock.lock();
        try {
            if (reservationId != null) {
                reservations.remove(reservationId);
            }
            callEvents.add(new CallEvent(
                    profile.profileId(), profile.quotaGroupId(), profile.provider(), profile.model(),
                    spec.taskType(), spec.thinkingLevel(), usage.inputTokens(), usage.cachedInputTokens(),
                    usage.outputTokens(), usage.thinkingTokens(), usage.costUsd(), usage.timestampUtc()));
            updateCalibrationLocked(
                    profile.provider(), profile.model(), spec.taskType(), spec.thinkingLevel(),
                    estimate.rawTotalInputTokens(), usage.inputTokens() + usage.cachedInputTokens());
            if (rateLimits != null && headerMode != HeaderMode.IGNORE) {
                upsertHeadersLocked(profile.profileId(), rateLimits, usage.timestampUtc());
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public CalibrationStats getCalibration(
            String provider, String model, String taskType, ThinkingLevel thinkingLevel) {
        Objects.requireNonNull(provider, "provider must not be null");
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(taskType, "taskType must not be null");
        Objects.requireNonNull(thinkingLevel, "thinkingLevel must not be null");
        lock.lock();
        try {
            return calibrations.get(new CalibrationKey(provider, model, taskType, thinkingLevel));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void reconcileHeaders(AccountProfile profile, RateLimitSnapshot rateLimits, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        if (rateLimits == null || headerMode == HeaderMode.IGNORE) {
            return;
        }
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        lock.lock();
        try {
            upsertHeadersLocked(profile.profileId(), rateLimits, now);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public BreakerStatus getBreaker(String profileId) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        lock.lock();
        try {
            return breakers.get(profileId);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveBreaker(BreakerStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        lock.lock();
        try {
            breakers.put(status.profileId(), status);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int prune(Duration retain, Instant nowUtc) {
        Objects.requireNonNull(retain, "retain must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Instant cutoff = now.minus(retain);

        lock.lock();
        try {
            int removed = 0;
            Iterator<CallEvent> evIt = callEvents.iterator();
            while (evIt.hasNext()) {
                if (evIt.next().timestampUtc().isBefore(cutoff)) {
                    evIt.remove();
                    removed++;
                }
            }
            cleanupExpiredReservationsLocked(now);
            headers.values().removeIf(h -> !isHeaderValid(h, now));
            return removed;
        } finally {
            lock.unlock();
        }
    }

    private void cleanupExpiredReservationsLocked(Instant now) {
        reservations.values().removeIf(r -> !r.expiresAtUtc().isAfter(now));
    }

    private boolean isHeaderValid(HeaderSnapshot hdr, Instant now) {
        if (hdr.resetAtUtc() != null) {
            return hdr.resetAtUtc().isAfter(now);
        }
        return !Duration.between(hdr.observedAtUtc(), now).minus(headerTtl).isPositive();
    }

    private static boolean matchesScope(String itemProfileId, String itemGroupId, AccountProfile profile) {
        if (profile.quotaGroupId() != null) {
            return profile.quotaGroupId().equals(itemGroupId);
        }
        return profile.profileId().equals(itemProfileId);
    }

    private void upsertHeadersLocked(String profileId, RateLimitSnapshot rl, Instant observedAt) {
        if (rl.remainingRequestsMinute() == null
                && rl.remainingTokensMinute() == null
                && rl.remainingRequestsDay() == null
                && rl.remainingTokensDay() == null
                && rl.resetAtUtc() == null) {
            return;
        }
        Instant resetAt = rl.resetAtUtc();
        if (resetAt == null && rl.retryAfterSec() != null) {
            resetAt = observedAt.plusMillis(Math.round(rl.retryAfterSec() * 1000.0));
        }
        headers.put(profileId, new HeaderSnapshot(
                rl.remainingRequestsMinute(), rl.remainingTokensMinute(),
                rl.remainingRequestsDay(), rl.remainingTokensDay(), resetAt, observedAt));
    }

    private void updateCalibrationLocked(
            String provider, String model, String taskType, ThinkingLevel thinkingLevel,
            int rawEstTotalInput, int actualTotalInput) {
        int[] outWindow = new int[calibrationWindow];
        int[] thinkWindow = new int[calibrationWindow];
        int collected = 0;
        for (int i = callEvents.size() - 1; i >= 0 && collected < calibrationWindow; i--) {
            CallEvent ev = callEvents.get(i);
            if (ev.provider().equals(provider)
                    && ev.model().equals(model)
                    && ev.taskType().equals(taskType)
                    && ev.thinkingLevel() == thinkingLevel) {
                outWindow[collected] = ev.actualOutputTokens();
                thinkWindow[collected] = ev.actualThinkingTokens();
                collected++;
            }
        }
        int[] outs = Arrays.copyOf(outWindow, collected);
        int[] thinks = Arrays.copyOf(thinkWindow, collected);
        int outP50 = percentile(outs, 0.50);
        int outP90 = percentile(outs, 0.90);
        int thinkP50 = percentile(thinks, 0.50);
        int thinkP90 = percentile(thinks, 0.90);

        CalibrationKey key = new CalibrationKey(provider, model, taskType, thinkingLevel);
        CalibrationStats prev = calibrations.get(key);
        int sampleCount = prev != null ? prev.sampleCount() + 1 : 1;
        double prevEwma = prev != null ? prev.inputRatioEwma() : 1.0;

        double newEwma;
        if (rawEstTotalInput > 0 && actualTotalInput > 0) {
            double obsRatio = actualTotalInput / (double) rawEstTotalInput;
            newEwma = prev == null ? obsRatio : (1.0 - ewmaAlpha) * prevEwma + ewmaAlpha * obsRatio;
        } else {
            newEwma = prevEwma;
        }

        calibrations.put(key, new CalibrationStats(
                provider, model, taskType, thinkingLevel, sampleCount, newEwma,
                outP50, outP90, thinkP50, thinkP90));
    }

    static int percentile(int[] values, double q) {
        if (values.length == 0) {
            return 0;
        }
        int[] sorted = values.clone();
        Arrays.sort(sorted);
        if (sorted.length == 1) {
            return sorted[0];
        }
        double pos = (sorted.length - 1) * q;
        int lo = (int) Math.floor(pos);
        int hi = (int) Math.ceil(pos);
        if (lo == hi) {
            return sorted[lo];
        }
        return (int) Math.round(sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo));
    }

    private record CallEvent(
            String profileId, String quotaGroupId, String provider, String model,
            String taskType, ThinkingLevel thinkingLevel, int actualInputTokens,
            int actualCachedTokens, int actualOutputTokens, int actualThinkingTokens,
            double costUsd, Instant timestampUtc) {

        int totalTokens() {
            return actualInputTokens + actualCachedTokens + actualOutputTokens + actualThinkingTokens;
        }
    }

    private record Reservation(
            String reservationId, String profileId, String quotaGroupId,
            int reservedTokens, double reservedCostUsd, Instant expiresAtUtc) {}

    private record HeaderSnapshot(
            Integer remainingRpm, Integer remainingTpm, Integer remainingRpd,
            Integer remainingTpd, Instant resetAtUtc, Instant observedAtUtc) {}

    private record CalibrationKey(
            String provider, String model, String taskType, ThinkingLevel thinkingLevel) {}
}
