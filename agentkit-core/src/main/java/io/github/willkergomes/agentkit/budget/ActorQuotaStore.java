package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.time.Instant;

/**
 * SPI for durable per-actor (user/tenant/session) quota storage.
 */
public interface ActorQuotaStore {

    ActorUsageSnapshot getUsage(
            String actorId, String scopeId, Instant dayStartUtc, Instant nowUtc);

    String reserve(
            String actorId,
            String scopeId,
            Modality modality,
            int estimatedTokens,
            double estimatedCostUsd,
            Duration ttl,
            Instant nowUtc);

    void releaseReservation(String reservationId);

    void recordUsage(
            String actorId,
            String scopeId,
            Modality modality,
            int actualTokens,
            double actualCostUsd,
            String reservationId,
            Instant timestampUtc);

    int prune(Duration retain, Instant nowUtc);
}
