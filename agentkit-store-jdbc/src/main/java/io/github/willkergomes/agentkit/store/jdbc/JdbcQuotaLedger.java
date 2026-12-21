package io.github.willkergomes.agentkit.store.jdbc;

import io.github.willkergomes.agentkit.budget.AccountProfile;
import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.BreakerStatus;
import io.github.willkergomes.agentkit.budget.CalibrationStats;
import io.github.willkergomes.agentkit.budget.CallSpec;
import io.github.willkergomes.agentkit.budget.CircuitState;
import io.github.willkergomes.agentkit.budget.ErrorKind;
import io.github.willkergomes.agentkit.budget.HeaderMode;
import io.github.willkergomes.agentkit.budget.QuotaLedger;
import io.github.willkergomes.agentkit.budget.QuotaWindows;
import io.github.willkergomes.agentkit.budget.RateLimitSnapshot;
import io.github.willkergomes.agentkit.budget.ThinkingLevel;
import io.github.willkergomes.agentkit.budget.TokenEstimate;
import io.github.willkergomes.agentkit.budget.UsageSnapshot;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import javax.sql.DataSource;

/**
 * Pure JDBC ACID {@link QuotaLedger} implementation supporting PostgreSQL, SQLite WAL, and H2.
 */
public final class JdbcQuotaLedger implements QuotaLedger {

    public static final double DEFAULT_EWMA_ALPHA = 0.2;
    public static final int DEFAULT_CALIBRATION_WINDOW = 200;
    public static final Duration DEFAULT_HEADER_TTL = Duration.ofSeconds(90);

    private final ReentrantLock lock = new ReentrantLock();
    private final DataSource dataSource;
    private final JdbcDialect dialect;
    private final Clock clock;
    private final HeaderMode headerMode;
    private final double ewmaAlpha;
    private final int calibrationWindow;
    private final Duration headerTtl;

    public JdbcQuotaLedger(DataSource dataSource) {
        this(
                dataSource,
                Clock.systemUTC(),
                HeaderMode.CONSERVATIVE,
                DEFAULT_EWMA_ALPHA,
                DEFAULT_CALIBRATION_WINDOW,
                DEFAULT_HEADER_TTL);
    }

    public JdbcQuotaLedger(DataSource dataSource, Clock clock, HeaderMode headerMode) {
        this(
                dataSource,
                clock,
                headerMode,
                DEFAULT_EWMA_ALPHA,
                DEFAULT_CALIBRATION_WINDOW,
                DEFAULT_HEADER_TTL);
    }

    public JdbcQuotaLedger(
            DataSource dataSource,
            Clock clock,
            HeaderMode headerMode,
            double ewmaAlpha,
            int calibrationWindow,
            Duration headerTtl) {
        this(
                dataSource,
                JdbcDialect.detect(Objects.requireNonNull(dataSource, "dataSource must not be null")),
                clock,
                headerMode,
                ewmaAlpha,
                calibrationWindow,
                headerTtl,
                true);
    }

    public JdbcQuotaLedger(
            DataSource dataSource,
            JdbcDialect dialect,
            Clock clock,
            HeaderMode headerMode,
            double ewmaAlpha,
            int calibrationWindow,
            Duration headerTtl,
            boolean autoInitializeSchema) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.dialect = Objects.requireNonNull(dialect, "dialect must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.headerMode = Objects.requireNonNull(headerMode, "headerMode must not be null");
        if (Double.isNaN(ewmaAlpha) || ewmaAlpha <= 0.0 || ewmaAlpha > 1.0) {
            throw new IllegalArgumentException("ewmaAlpha must be in (0.0, 1.0], got " + ewmaAlpha);
        }
        if (calibrationWindow <= 0) {
            throw new IllegalArgumentException(
                    "calibrationWindow must be positive, got " + calibrationWindow);
        }
        this.ewmaAlpha = ewmaAlpha;
        this.calibrationWindow = calibrationWindow;
        this.headerTtl = Objects.requireNonNull(headerTtl, "headerTtl must not be null");
        if (autoInitializeSchema) {
            JdbcSchemaInitializer.initialize(this.dataSource, this.dialect);
        }
    }

    public JdbcDialect dialect() {
        return dialect;
    }

    @Override
    public HeaderMode headerMode() {
        return headerMode;
    }

    @Override
    public UsageSnapshot getUsage(AccountProfile profile, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        long nowMs = now.toEpochMilli();
        long minuteStartMs = now.minusSeconds(60).toEpochMilli();
        long dayStartMs = QuotaWindows.dayStartUtc(profile, now).toEpochMilli();
        long monthStartMs = QuotaWindows.monthStartUtc(profile, now).toEpochMilli();
        long minWindowMs = Math.min(minuteStartMs, Math.min(dayStartMs, monthStartMs));

        boolean useGroup = profile.quotaGroupId() != null;
        String scopeCol = useGroup ? "quota_group_id" : "profile_id";
        String scopeVal = useGroup ? profile.quotaGroupId() : profile.profileId();

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "getUsage",
                    conn -> queryUsage(
                            conn,
                            profile.profileId(),
                            scopeCol,
                            scopeVal,
                            now,
                            nowMs,
                            minuteStartMs,
                            dayStartMs,
                            monthStartMs,
                            minWindowMs));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public String reserve(
            AccountProfile profile, TokenEstimate estimate, Duration ttl, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(estimate, "estimate must not be null");
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        Duration effectiveTtl =
                (ttl == null || ttl.compareTo(Duration.ofSeconds(1)) < 0)
                        ? Duration.ofSeconds(1)
                        : ttl;
        long nowMs = now.toEpochMilli();
        long expiresAtMs = now.plus(effectiveTtl).toEpochMilli();
        String reservationId = UUID.randomUUID().toString();

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "reserve",
                    conn -> {
                        try (PreparedStatement del =
                                conn.prepareStatement(
                                        "DELETE FROM reservations WHERE expires_at_utc <= ?")) {
                            del.setLong(1, nowMs);
                            del.executeUpdate();
                        }
                        try (PreparedStatement ins =
                                conn.prepareStatement(
                                        """
                                        INSERT INTO reservations (
                                            reservation_id, profile_id, quota_group_id,
                                            reserved_tokens, reserved_cost_usd, expires_at_utc
                                        ) VALUES (?, ?, ?, ?, ?, ?)""")) {
                            ins.setString(1, reservationId);
                            ins.setString(2, profile.profileId());
                            JdbcSchemaInitializer.setNullableString(ins, 3, profile.quotaGroupId());
                            ins.setInt(4, estimate.worstCaseTotalTokens());
                            ins.setDouble(5, estimate.estimatedCostUsd());
                            ins.setLong(6, expiresAtMs);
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
                    "releaseReservation",
                    conn -> {
                        try (PreparedStatement del =
                                conn.prepareStatement(
                                        "DELETE FROM reservations WHERE reservation_id = ?")) {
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
            JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "recordCall",
                    conn -> {
                        if (reservationId != null && !reservationId.isEmpty()) {
                            try (PreparedStatement del =
                                    conn.prepareStatement(
                                            "DELETE FROM reservations WHERE reservation_id = ?")) {
                                del.setString(1, reservationId);
                                del.executeUpdate();
                            }
                        }

                        try (PreparedStatement ins =
                                conn.prepareStatement(
                                        """
                                        INSERT INTO call_events (
                                            profile_id, quota_group_id, provider, model, task_type,
                                            thinking_level, actual_input_tokens, actual_cached_tokens,
                                            actual_output_tokens, actual_thinking_tokens, cost_usd,
                                            timestamp_utc
                                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
                            ins.setString(1, profile.profileId());
                            JdbcSchemaInitializer.setNullableString(ins, 2, profile.quotaGroupId());
                            ins.setString(3, profile.provider());
                            ins.setString(4, profile.model());
                            ins.setString(5, spec.taskType());
                            ins.setString(6, spec.thinkingLevel().name());
                            ins.setInt(7, usage.inputTokens());
                            ins.setInt(8, usage.cachedInputTokens());
                            ins.setInt(9, usage.outputTokens());
                            ins.setInt(10, usage.thinkingTokens());
                            ins.setDouble(11, usage.costUsd());
                            ins.setLong(12, usage.timestampUtc().toEpochMilli());
                            ins.executeUpdate();
                        }

                        updateCalibration(
                                conn,
                                profile.provider(),
                                profile.model(),
                                spec.taskType(),
                                spec.thinkingLevel(),
                                estimate.rawTotalInputTokens(),
                                usage.inputTokens() + usage.cachedInputTokens());

                        if (rateLimits != null && headerMode != HeaderMode.IGNORE) {
                            upsertHeaders(
                                    conn, profile.profileId(), rateLimits, usage.timestampUtc());
                        }
                        return null;
                    });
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
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "getCalibration",
                    conn -> {
                        try (PreparedStatement ps =
                                conn.prepareStatement(
                                        """
                                        SELECT sample_count, input_ratio_ewma,
                                               output_tokens_p50, output_tokens_p90,
                                               thinking_tokens_p50, thinking_tokens_p90
                                        FROM calibration_stats
                                        WHERE provider = ? AND model = ? AND task_type = ?
                                          AND thinking_level = ?""")) {
                            ps.setString(1, provider);
                            ps.setString(2, model);
                            ps.setString(3, taskType);
                            ps.setString(4, thinkingLevel.name());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) {
                                    return null;
                                }
                                return new CalibrationStats(
                                        provider,
                                        model,
                                        taskType,
                                        thinkingLevel,
                                        rs.getInt("sample_count"),
                                        rs.getDouble("input_ratio_ewma"),
                                        rs.getInt("output_tokens_p50"),
                                        rs.getInt("output_tokens_p90"),
                                        rs.getInt("thinking_tokens_p50"),
                                        rs.getInt("thinking_tokens_p90"));
                            }
                        }
                    });
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void reconcileHeaders(
            AccountProfile profile, RateLimitSnapshot rateLimits, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        if (rateLimits == null || headerMode == HeaderMode.IGNORE) {
            return;
        }
        Instant now = nowUtc != null ? nowUtc : clock.instant();
        lock.lock();
        try {
            JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "reconcileHeaders",
                    conn -> {
                        upsertHeaders(conn, profile.profileId(), rateLimits, now);
                        return null;
                    });
        } finally {
            lock.unlock();
        }
    }

    @Override
    public BreakerStatus getBreaker(String profileId) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "getBreaker",
                    conn -> {
                        try (PreparedStatement ps =
                                conn.prepareStatement(
                                        """
                                        SELECT state, failure_count, last_error_kind,
                                               opened_until_utc, reason
                                        FROM circuit_breakers
                                        WHERE profile_id = ?""")) {
                            ps.setString(1, profileId);
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) {
                                    return null;
                                }
                                String errKindRaw = rs.getString("last_error_kind");
                                ErrorKind errKind =
                                        errKindRaw == null ? null : ErrorKind.valueOf(errKindRaw);
                                Instant openedUntil =
                                        JdbcSchemaInitializer.getNullableInstant(
                                                rs, "opened_until_utc");
                                return new BreakerStatus(
                                        profileId,
                                        CircuitState.valueOf(rs.getString("state")),
                                        rs.getInt("failure_count"),
                                        errKind,
                                        openedUntil,
                                        rs.getString("reason"));
                            }
                        }
                    });
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void saveBreaker(BreakerStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        lock.lock();
        try {
            JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "saveBreaker",
                    conn -> {
                        try (PreparedStatement del =
                                conn.prepareStatement(
                                        "DELETE FROM circuit_breakers WHERE profile_id = ?")) {
                            del.setString(1, status.profileId());
                            del.executeUpdate();
                        }
                        try (PreparedStatement ins =
                                conn.prepareStatement(
                                        """
                                        INSERT INTO circuit_breakers (
                                            profile_id, state, failure_count, last_error_kind,
                                            opened_until_utc, reason
                                        ) VALUES (?, ?, ?, ?, ?, ?)""")) {
                            ins.setString(1, status.profileId());
                            ins.setString(2, status.state().name());
                            ins.setInt(3, status.failureCount());
                            JdbcSchemaInitializer.setNullableString(
                                    ins,
                                    4,
                                    status.lastErrorKind() == null
                                            ? null
                                            : status.lastErrorKind().name());
                            JdbcSchemaInitializer.setNullableLong(
                                    ins,
                                    5,
                                    status.openedUntilUtc() == null
                                            ? null
                                            : status.openedUntilUtc().toEpochMilli());
                            ins.setString(6, status.reason());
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
        long headerObservedCutoffMs = now.minus(headerTtl).toEpochMilli();

        lock.lock();
        try {
            return JdbcSchemaInitializer.inTransaction(
                    dataSource,
                    dialect,
                    "prune",
                    conn -> {
                        int removed;
                        try (PreparedStatement delEvents =
                                conn.prepareStatement(
                                        "DELETE FROM call_events WHERE timestamp_utc < ?")) {
                            delEvents.setLong(1, cutoffMs);
                            removed = delEvents.executeUpdate();
                        }
                        try (PreparedStatement delRes =
                                conn.prepareStatement(
                                        "DELETE FROM reservations WHERE expires_at_utc <= ?")) {
                            delRes.setLong(1, nowMs);
                            delRes.executeUpdate();
                        }
                        try (PreparedStatement delHeaders =
                                conn.prepareStatement(
                                        """
                                        DELETE FROM header_snapshots
                                        WHERE (reset_at_utc IS NOT NULL AND reset_at_utc <= ?)
                                           OR (reset_at_utc IS NULL AND observed_at_utc < ?)""")) {
                            delHeaders.setLong(1, nowMs);
                            delHeaders.setLong(2, headerObservedCutoffMs);
                            delHeaders.executeUpdate();
                        }
                        return removed;
                    });
        } finally {
            lock.unlock();
        }
    }

    private UsageSnapshot queryUsage(
            Connection conn,
            String profileId,
            String scopeCol,
            String scopeVal,
            Instant now,
            long nowMs,
            long minuteStartMs,
            long dayStartMs,
            long monthStartMs,
            long minWindowMs)
            throws SQLException {
        int reqMin = 0;
        int tokMin = 0;
        Instant oldestMin = null;
        int reqDay = 0;
        int tokDay = 0;
        double spendDay = 0.0;
        double spendMonth = 0.0;

        String eventsSql =
                """
                SELECT
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN 1 ELSE 0 END), 0) AS req_min,
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN
                        (actual_input_tokens + actual_cached_tokens
                         + actual_output_tokens + actual_thinking_tokens)
                        ELSE 0 END), 0) AS tok_min,
                    MIN(CASE WHEN timestamp_utc >= ? THEN timestamp_utc ELSE NULL END) AS oldest_min,
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN 1 ELSE 0 END), 0) AS req_day,
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN
                        (actual_input_tokens + actual_cached_tokens
                         + actual_output_tokens + actual_thinking_tokens)
                        ELSE 0 END), 0) AS tok_day,
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN cost_usd ELSE 0.0 END), 0.0) AS spend_day,
                    COALESCE(SUM(CASE WHEN timestamp_utc >= ? THEN cost_usd ELSE 0.0 END), 0.0) AS spend_month
                FROM call_events
                WHERE %s = ? AND timestamp_utc >= ?"""
                        .formatted(scopeCol);

        try (PreparedStatement ps = conn.prepareStatement(eventsSql)) {
            ps.setLong(1, minuteStartMs);
            ps.setLong(2, minuteStartMs);
            ps.setLong(3, minuteStartMs);
            ps.setLong(4, dayStartMs);
            ps.setLong(5, dayStartMs);
            ps.setLong(6, dayStartMs);
            ps.setLong(7, monthStartMs);
            ps.setString(8, scopeVal);
            ps.setLong(9, minWindowMs);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    reqMin = rs.getInt("req_min");
                    tokMin = rs.getInt("tok_min");
                    oldestMin = JdbcSchemaInitializer.getNullableInstant(rs, "oldest_min");
                    reqDay = rs.getInt("req_day");
                    tokDay = rs.getInt("tok_day");
                    spendDay = rs.getDouble("spend_day");
                    spendMonth = rs.getDouble("spend_month");
                }
            }
        }

        int resReqs = 0;
        int resToks = 0;
        double resCost = 0.0;
        String resSql =
                """
                SELECT
                    COUNT(*) AS res_reqs,
                    COALESCE(SUM(reserved_tokens), 0) AS res_toks,
                    COALESCE(SUM(reserved_cost_usd), 0.0) AS res_cost
                FROM reservations
                WHERE %s = ? AND expires_at_utc > ?"""
                        .formatted(scopeCol);

        try (PreparedStatement ps = conn.prepareStatement(resSql)) {
            ps.setString(1, scopeVal);
            ps.setLong(2, nowMs);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    resReqs = rs.getInt("res_reqs");
                    resToks = rs.getInt("res_toks");
                    resCost = rs.getDouble("res_cost");
                }
            }
        }

        Integer hdrRpm = null;
        Integer hdrTpm = null;
        Integer hdrRpd = null;
        Integer hdrTpd = null;
        Instant hdrReset = null;
        if (headerMode != HeaderMode.IGNORE) {
            try (PreparedStatement ps =
                    conn.prepareStatement(
                            """
                            SELECT remaining_rpm, remaining_tpm, remaining_rpd, remaining_tpd,
                                   reset_at_utc, observed_at_utc
                            FROM header_snapshots
                            WHERE profile_id = ?""")) {
                ps.setString(1, profileId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Instant resetAt =
                                JdbcSchemaInitializer.getNullableInstant(rs, "reset_at_utc");
                        Instant observedAt =
                                Instant.ofEpochMilli(rs.getLong("observed_at_utc"));
                        if (isHeaderValid(resetAt, observedAt, now)) {
                            hdrRpm = JdbcSchemaInitializer.getNullableInt(rs, "remaining_rpm");
                            hdrTpm = JdbcSchemaInitializer.getNullableInt(rs, "remaining_tpm");
                            hdrRpd = JdbcSchemaInitializer.getNullableInt(rs, "remaining_rpd");
                            hdrTpd = JdbcSchemaInitializer.getNullableInt(rs, "remaining_tpd");
                            hdrReset = resetAt;
                        }
                    }
                }
            }
        }

        return new UsageSnapshot(
                profileId,
                reqMin,
                tokMin,
                reqDay,
                tokDay,
                spendDay,
                spendMonth,
                resReqs,
                resToks,
                resCost,
                oldestMin,
                hdrRpm,
                hdrTpm,
                hdrRpd,
                hdrTpd,
                hdrReset);
    }

    private boolean isHeaderValid(Instant resetAt, Instant observedAt, Instant now) {
        if (resetAt != null) {
            return resetAt.isAfter(now);
        }
        return !Duration.between(observedAt, now).minus(headerTtl).isPositive();
    }

    private void upsertHeaders(
            Connection conn, String profileId, RateLimitSnapshot rl, Instant observedAt)
            throws SQLException {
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
        try (PreparedStatement del =
                conn.prepareStatement("DELETE FROM header_snapshots WHERE profile_id = ?")) {
            del.setString(1, profileId);
            del.executeUpdate();
        }
        try (PreparedStatement ins =
                conn.prepareStatement(
                        """
                        INSERT INTO header_snapshots (
                            profile_id, remaining_rpm, remaining_tpm, remaining_rpd,
                            remaining_tpd, reset_at_utc, observed_at_utc
                        ) VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
            ins.setString(1, profileId);
            JdbcSchemaInitializer.setNullableInt(ins, 2, rl.remainingRequestsMinute());
            JdbcSchemaInitializer.setNullableInt(ins, 3, rl.remainingTokensMinute());
            JdbcSchemaInitializer.setNullableInt(ins, 4, rl.remainingRequestsDay());
            JdbcSchemaInitializer.setNullableInt(ins, 5, rl.remainingTokensDay());
            JdbcSchemaInitializer.setNullableLong(
                    ins, 6, resetAt == null ? null : resetAt.toEpochMilli());
            ins.setLong(7, observedAt.toEpochMilli());
            ins.executeUpdate();
        }
    }

    private void updateCalibration(
            Connection conn,
            String provider,
            String model,
            String taskType,
            ThinkingLevel thinkingLevel,
            int rawEstTotalInput,
            int actualTotalInput)
            throws SQLException {
        int[] outWindow = new int[calibrationWindow];
        int[] thinkWindow = new int[calibrationWindow];
        int collected = 0;

        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT actual_output_tokens, actual_thinking_tokens
                        FROM call_events
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?
                        ORDER BY id DESC
                        LIMIT ?""")) {
            ps.setString(1, provider);
            ps.setString(2, model);
            ps.setString(3, taskType);
            ps.setString(4, thinkingLevel.name());
            ps.setInt(5, calibrationWindow);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && collected < calibrationWindow) {
                    outWindow[collected] = rs.getInt("actual_output_tokens");
                    thinkWindow[collected] = rs.getInt("actual_thinking_tokens");
                    collected++;
                }
            }
        }

        int[] outs = Arrays.copyOf(outWindow, collected);
        int[] thinks = Arrays.copyOf(thinkWindow, collected);
        int outP50 = percentile(outs, 0.50);
        int outP90 = percentile(outs, 0.90);
        int thinkP50 = percentile(thinks, 0.50);
        int thinkP90 = percentile(thinks, 0.90);

        boolean hasPrev = false;
        int prevSamples = 0;
        double prevEwma = 1.0;
        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT sample_count, input_ratio_ewma
                        FROM calibration_stats
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?""")) {
            ps.setString(1, provider);
            ps.setString(2, model);
            ps.setString(3, taskType);
            ps.setString(4, thinkingLevel.name());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hasPrev = true;
                    prevSamples = rs.getInt("sample_count");
                    prevEwma = rs.getDouble("input_ratio_ewma");
                }
            }
        }

        int sampleCount = hasPrev ? prevSamples + 1 : 1;
        double newEwma;
        if (rawEstTotalInput > 0 && actualTotalInput > 0) {
            double obsRatio = actualTotalInput / (double) rawEstTotalInput;
            newEwma = !hasPrev ? obsRatio : (1.0 - ewmaAlpha) * prevEwma + ewmaAlpha * obsRatio;
        } else {
            newEwma = prevEwma;
        }

        try (PreparedStatement del =
                conn.prepareStatement(
                        """
                        DELETE FROM calibration_stats
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?""")) {
            del.setString(1, provider);
            del.setString(2, model);
            del.setString(3, taskType);
            del.setString(4, thinkingLevel.name());
            del.executeUpdate();
        }
        try (PreparedStatement ins =
                conn.prepareStatement(
                        """
                        INSERT INTO calibration_stats (
                            provider, model, task_type, thinking_level,
                            sample_count, input_ratio_ewma,
                            output_tokens_p50, output_tokens_p90,
                            thinking_tokens_p50, thinking_tokens_p90
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ins.setString(1, provider);
            ins.setString(2, model);
            ins.setString(3, taskType);
            ins.setString(4, thinkingLevel.name());
            ins.setInt(5, sampleCount);
            ins.setDouble(6, newEwma);
            ins.setInt(7, outP50);
            ins.setInt(8, outP90);
            ins.setInt(9, thinkP50);
            ins.setInt(10, thinkP90);
            ins.executeUpdate();
        }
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
}
