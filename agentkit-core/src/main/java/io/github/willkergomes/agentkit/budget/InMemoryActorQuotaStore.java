package io.github.willkergomes.agentkit.budget;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, Virtual-Thread-friendly in-memory {@link ActorQuotaStore} implementation.
 */
public final class InMemoryActorQuotaStore implements ActorQuotaStore {

    private final ReentrantLock lock = new ReentrantLock();
    private final Clock clock;
    private final List<ActorEvent> events = new ArrayList<>();
    private final Map<String, ActorReservation> reservations = new LinkedHashMap<>();

    public InMemoryActorQuotaStore() {
        this(Clock.systemUTC());
    }

    public InMemoryActorQuotaStore(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ActorUsageSnapshot getUsage(
            String actorId, String scopeId, Instant dayStartUtc, Instant nowUtc) {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(dayStartUtc, "dayStartUtc must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Instant minuteStart = now.minusSeconds(60);

        lock.lock();
        try {
            int reqMin = 0;
            Instant oldestMin = null;
            int textDay = 0;
            int mmDay = 0;
            int mmScope = 0;
            int toksDay = 0;
            double spendDay = 0.0;

            for (ActorEvent ev : events) {
                if (!ev.actorId().equals(actorId)) {
                    continue;
                }
                Instant ts = ev.timestampUtc();
                if (!ts.isBefore(minuteStart)) {
                    reqMin++;
                    if (oldestMin == null || ts.isBefore(oldestMin)) {
                        oldestMin = ts;
                    }
                }
                if (!ts.isBefore(dayStartUtc)) {
                    if (ev.modality() == Modality.TEXT) {
                        textDay++;
                    } else {
                        mmDay++;
                    }
                    toksDay += ev.actualTokens();
                    spendDay += ev.actualCostUsd();
                }
                if (scopeId != null
                        && scopeId.equals(ev.scopeId())
                        && ev.modality() == Modality.MULTIMODAL) {
                    mmScope++;
                }
            }

            int resMin = 0;
            int resTextDay = 0;
            int resMmDay = 0;
            int resMmScope = 0;
            int resToksDay = 0;
            double resCost = 0.0;

            for (ActorReservation res : reservations.values()) {
                if (!res.expiresAtUtc().isAfter(now) || !res.actorId().equals(actorId)) {
                    continue;
                }
                resMin++;
                if (res.modality() == Modality.TEXT) {
                    resTextDay++;
                } else {
                    resMmDay++;
                    if (scopeId != null && scopeId.equals(res.scopeId())) {
                        resMmScope++;
                    }
                }
                resToksDay += res.estimatedTokens();
                resCost += res.estimatedCostUsd();
            }

            return new ActorUsageSnapshot(
                    actorId,
                    reqMin,
                    textDay,
                    mmDay,
                    mmScope,
                    toksDay,
                    spendDay,
                    resMin,
                    resTextDay,
                    resMmDay,
                    resMmScope,
                    resToksDay,
                    resCost,
                    oldestMin);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public String reserve(
            String actorId,
            String scopeId,
            Modality modality,
            int estimatedTokens,
            double estimatedCostUsd,
            Duration ttl,
            Instant nowUtc) {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(modality, "modality must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Duration effectiveTtl =
                (ttl == null || ttl.compareTo(Duration.ofSeconds(1)) < 0)
                        ? Duration.ofSeconds(1)
                        : ttl;
        String reservationId = UUID.randomUUID().toString();

        lock.lock();
        try {
            cleanupExpiredLocked(now);
            reservations.put(
                    reservationId,
                    new ActorReservation(
                            reservationId,
                            actorId,
                            scopeId,
                            modality,
                            Math.max(0, estimatedTokens),
                            Math.max(0.0, estimatedCostUsd),
                            now.plus(effectiveTtl)));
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
    public void recordUsage(
            String actorId,
            String scopeId,
            Modality modality,
            int actualTokens,
            double actualCostUsd,
            String reservationId,
            Instant timestampUtc) {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(modality, "modality must not be null");
        Instant ts = timestampUtc != null ? timestampUtc : clock.instant();

        lock.lock();
        try {
            if (reservationId != null) {
                reservations.remove(reservationId);
            }
            events.add(
                    new ActorEvent(
                            actorId,
                            scopeId,
                            modality,
                            Math.max(0, actualTokens),
                            Math.max(0.0, actualCostUsd),
                            ts));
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
            Iterator<ActorEvent> it = events.iterator();
            while (it.hasNext()) {
                if (it.next().timestampUtc().isBefore(cutoff)) {
                    it.remove();
                    removed++;
                }
            }
            cleanupExpiredLocked(now);
            return removed;
        } finally {
            lock.unlock();
        }
    }

    private void cleanupExpiredLocked(Instant now) {
        reservations.values().removeIf(r -> !r.expiresAtUtc().isAfter(now));
    }

    private record ActorEvent(
            String actorId,
            String scopeId,
            Modality modality,
            int actualTokens,
            double actualCostUsd,
            Instant timestampUtc) {}

    private record ActorReservation(
            String reservationId,
            String actorId,
            String scopeId,
            Modality modality,
            int estimatedTokens,
            double estimatedCostUsd,
            Instant expiresAtUtc) {}
}
