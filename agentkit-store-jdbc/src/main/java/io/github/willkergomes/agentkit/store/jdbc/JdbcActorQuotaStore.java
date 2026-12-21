package io.github.willkergomes.agentkit.store.jdbc;

import io.github.willkergomes.agentkit.budget.ActorQuotaStore;
import io.github.willkergomes.agentkit.budget.ActorUsageSnapshot;
import io.github.willkergomes.agentkit.budget.Modality;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import javax.sql.DataSource;

/**
 * Pure JDBC ACID {@link ActorQuotaStore} implementation supporting PostgreSQL, SQLite WAL, and H2.
 */
public final class JdbcActorQuotaStore implements ActorQuotaStore {

    private final ReentrantLock lock = new ReentrantLock();
    private final DataSource dataSource;
    private final JdbcDialect dialect;
    private final Clock clock;

    public JdbcActorQuotaStore(DataSource dataSource) {
        this(dataSource, Clock.systemUTC());
    }

    public JdbcActorQuotaStore(DataSource dataSource, Clock clock) {
        this(
                dataSource,
                JdbcDialect.detect(Objects.requireNonNull(dataSource, "dataSource must not be null")),
                clock,
                true);
    }

    public JdbcActorQuotaStore(
            DataSource dataSource,
            JdbcDialect dialect,
            Clock clock,
            boolean autoInitializeSchema) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.dialect = Objects.requireNonNull(dialect, "dialect must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (autoInitializeSchema) {
            JdbcSchemaInitializer.initialize(this.dataSource, this.dialect);
        }
    }

    public JdbcDialect dialect() {
        return dialect;
    }

    @Override
    public ActorUsageSnapshot getUsage(
            String actorId, String scopeId, Instant dayStartUtc, Instant nowUtc) {
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(dayStartUtc, "dayStartUtc must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        long nowMs = now.toEpochMilli();
        long minuteStartMs = now.minusSeconds(60).toEpochMilli();
        long dayStartMs = dayStartUtc.toEpochMilli();

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "actor.getUsage",
                    conn -> queryUsage(conn, actorId, scopeId, nowMs, minuteStartMs, dayStartMs));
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
        long nowMs = now.toEpochMilli();
        long expiresAtMs = now.plus(effectiveTtl).toEpochMilli();
        String reservationId = UUID.randomUUID().toString();
        int safeTokens = Math.max(0, estimatedTokens);
        double safeCost = Math.max(0.0, estimatedCostUsd);

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "actor.reserve",
                    conn -> {
                        try (PreparedStatement del =
                                conn.prepareStatement(
                                        "DELETE FROM actor_reservations WHERE expires_at_utc <= ?")) {
                            del.setLong(1, nowMs);
                            del.executeUpdate();
                        }
                        try (PreparedStatement ins =
                                conn.prepareStatement(
                                        """
                                        INSERT INTO actor_reservations (
                                            reservation_id, actor_id, scope_id, modality,
                                            estimated_tokens, estimated_cost_usd, expires_at_utc
                                        ) VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
                            ins.setString(1, reservationId);
                            ins.setString(2, actorId);
                            JdbcSchemaInitializer.setNullableString(ins, 3, scopeId);
                            ins.setString(4, modality.name());
                            ins.setInt(5, safeTokens);
                            ins.setDouble(6, safeCost);
                            ins.setLong(7, expiresAtMs);
                            ins.executeUpdate();
                        }
                        return reservationId;
                    });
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
            JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "actor.releaseReservation",
                    conn -> {
                        try (PreparedStatement del =
                                conn.prepareStatement(
                                        "DELETE FROM actor_reservations WHERE reservation_id = ?")) {
                            del.setString(1, reservationId);
                            del.executeUpdate();
                        }
                        return null;
                    });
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
        int safeTokens = Math.max(0, actualTokens);
        double safeCost = Math.max(0.0, actualCostUsd);

        lock.lock();
        try {
            JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "actor.recordUsage",
                    conn -> {
                        if (reservationId != null && !reservationId.isEmpty()) {
                            try (PreparedStatement del =
                                    conn.prepareStatement(
                                            "DELETE FROM actor_reservations WHERE reservation_id = ?")) {
                                del.setString(1, reservationId);
                                del.executeUpdate();
                            }
                        }
                        try (PreparedStatement ins =
                                conn.prepareStatement(
                                        """
                                        INSERT INTO actor_usage_events (
                                            actor_id, scope_id, modality,
                                            actual_tokens, actual_cost_usd, timestamp_utc
                                        ) VALUES (?, ?, ?, ?, ?, ?)""")) {
                            ins.setString(1, actorId);
                            JdbcSchemaInitializer.setNullableString(ins, 2, scopeId);
                            ins.setString(3, modality.name());
                            ins.setInt(4, safeTokens);
                            ins.setDouble(5, safeCost);
                            ins.setLong(6, ts.toEpochMilli());
                            ins.executeUpdate();
                        }
                        return null;
                    });
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int prune(Duration retain, Instant nowUtc) {
        Objects.requireNonNull(retain, "retain must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        long cutoffMs = now.minus(retain).toEpochMilli();
        long nowMs = now.toEpochMilli();

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "actor.prune",
                    conn -> {
                        int removed;
                        try (PreparedStatement delEv =
                                conn.prepareStatement(
                                        "DELETE FROM actor_usage_events WHERE timestamp_utc < ?")) {
                            delEv.setLong(1, cutoffMs);
                            removed = delEv.executeUpdate();
                        }
                        try (PreparedStatement delRes =
                                conn.prepareStatement(
                                        "DELETE FROM actor_reservations WHERE expires_at_utc <= ?")) {
                            delRes.setLong(1, nowMs);
                            delRes.executeUpdate();
                        }
                        return removed;
                    });
        } finally {
            lock.unlock();
        }
    }

    private ActorUsageSnapshot queryUsage(
            Connection conn,
            String actorId,
            String scopeId,
            long nowMs,
            long minuteStartMs,
            long dayStartMs)
            throws SQLException {
        int reqMin = 0;
        Instant oldestMin = null;
        int textDay = 0;
        int mmDay = 0;
        int mmScope = 0;
        int toksDay = 0;
        double spendDay = 0.0;

        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT
                            COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN 1 ELSE 0 END), 0) AS req_min,
                            MIN(CASE WHEN timestamp_utc >= ? THEN timestamp_utc ELSE NULL END) AS oldest_min,
                            COALESCE(SUM(CASE WHEN timestamp_utc >= ? AND modality = 'TEXT' THEN 1 ELSE 0 END), 0) AS text_day,
                            COALESCE(SUM(CASE WHEN timestamp_utc >= ? AND modality = 'MULTIMODAL' THEN 1 ELSE 0 END), 0) AS mm_day,
                            COALESCE(SUM(CASE WHEN scope_id = ? AND modality = 'MULTIMODAL' THEN 1 ELSE 0 END), 0) AS mm_scope,
                            COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN actual_tokens ELSE 0 END), 0) AS toks_day,
                            COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN actual_cost_usd ELSE 0.0 END), 0.0) AS spend_day
                        FROM actor_usage_events
                        WHERE actor_id = ?""")) {
            ps.setLong(1, minuteStartMs);
            ps.setLong(2, minuteStartMs);
            ps.setLong(3, dayStartMs);
            ps.setLong(4, dayStartMs);
            JdbcSchemaInitializer.setNullableString(ps, 5, scopeId);
            ps.setLong(6, dayStartMs);
            ps.setLong(7, dayStartMs);
            ps.setString(8, actorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    reqMin = rs.getInt("req_min");
                    oldestMin = JdbcSchemaInitializer.getNullableInstant(rs, "oldest_min");
                    textDay = rs.getInt("text_day");
                    mmDay = rs.getInt("mm_day");
                    mmScope = scopeId == null ? 0 : rs.getInt("mm_scope");
                    toksDay = rs.getInt("toks_day");
                    spendDay = rs.getDouble("spend_day");
                }
            }
        }

        int resMin = 0;
        int resTextDay = 0;
        int resMmDay = 0;
        int resMmScope = 0;
        int resToksDay = 0;
        double resCost = 0.0;

        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT
                            COUNT(*) AS res_min,
                            COALESCE(SUM(CASE WHEN modality = 'TEXT' THEN 1 ELSE 0 END), 0) AS res_text_day,
                            COALESCE(SUM(CASE WHEN modality = 'MULTIMODAL' THEN 1 ELSE 0 END), 0) AS res_mm_day,
                            COALESCE(SUM(CASE WHEN modality = 'MULTIMODAL' AND scope_id = ? THEN 1 ELSE 0 END), 0) AS res_mm_scope,
                            COALESCE(SUM(estimated_tokens), 0) AS res_toks_day,
                            COALESCE(SUM(estimated_cost_usd), 0.0) AS res_cost
                        FROM actor_reservations
                        WHERE actor_id = ? AND expires_at_utc > ?""")) {
            JdbcSchemaInitializer.setNullableString(ps, 1, scopeId);
            ps.setString(2, actorId);
            ps.setLong(3, nowMs);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    resMin = rs.getInt("res_min");
                    resTextDay = rs.getInt("res_text_day");
                    resMmDay = rs.getInt("res_mm_day");
                    resMmScope = scopeId == null ? 0 : rs.getInt("res_mm_scope");
                    resToksDay = rs.getInt("res_toks_day");
                    resCost = rs.getDouble("res_cost");
                }
            }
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
    }
}
