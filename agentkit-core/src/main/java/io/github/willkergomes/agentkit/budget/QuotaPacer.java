package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Global dispatch pacer enforcing a minimum interval between consecutive calls with 1-step rollback.
 */
public final class QuotaPacer {

    private final ReentrantLock lock = new ReentrantLock();
    private final Duration minInterval;
    private Instant lastDispatchUtc;
    private Instant prevDispatchUtc;

    public QuotaPacer(Duration minInterval) {
        Objects.requireNonNull(minInterval, "minInterval must not be null");
        if (minInterval.isNegative()) {
            throw new IllegalArgumentException(
                    "minInterval must not be negative, got " + minInterval);
        }
        this.minInterval = minInterval;
    }

    public Duration minInterval() {
        return minInterval;
    }

    public double waitSeconds(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        lock.lock();
        try {
            if (minInterval.isZero() || lastDispatchUtc == null) {
                return 0.0;
            }
            Duration elapsed = Duration.between(lastDispatchUtc, now);
            if (!elapsed.isNegative() && elapsed.compareTo(minInterval) < 0) {
                double rem = minInterval.minus(elapsed).toMillis() / 1000.0;
                return Math.round(rem * 1000.0) / 1000.0;
            }
            return 0.0;
        } finally {
            lock.unlock();
        }
    }

    public void markDispatched(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        lock.lock();
        try {
            prevDispatchUtc = lastDispatchUtc;
            lastDispatchUtc = now;
        } finally {
            lock.unlock();
        }
    }

    public void rollback() {
        lock.lock();
        try {
            lastDispatchUtc = prevDispatchUtc;
        } finally {
            lock.unlock();
        }
    }
}
