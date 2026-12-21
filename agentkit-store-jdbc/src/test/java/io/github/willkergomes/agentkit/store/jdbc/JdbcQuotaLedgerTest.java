package io.github.willkergomes.agentkit.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.willkergomes.agentkit.budget.AccountProfile;
import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.BreakerStatus;
import io.github.willkergomes.agentkit.budget.BudgetRouter;
import io.github.willkergomes.agentkit.budget.CalibrationStats;
import io.github.willkergomes.agentkit.budget.CallSpec;
import io.github.willkergomes.agentkit.budget.CircuitState;
import io.github.willkergomes.agentkit.budget.DefaultTokenEstimator;
import io.github.willkergomes.agentkit.budget.ErrorKind;
import io.github.willkergomes.agentkit.budget.HeaderMode;
import io.github.willkergomes.agentkit.budget.RateLimitPolicy;
import io.github.willkergomes.agentkit.budget.RateLimitSnapshot;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.budget.RoutingDecision;
import io.github.willkergomes.agentkit.budget.ThinkingLevel;
import io.github.willkergomes.agentkit.budget.Tier;
import io.github.willkergomes.agentkit.budget.TokenEstimate;
import io.github.willkergomes.agentkit.budget.UsageSnapshot;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;

class JdbcQuotaLedgerTest {

    private static final Instant T0 = Instant.parse("2026-06-10T12:00:00Z");

    @TempDir Path tempDir;

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration d) {
            this.current = this.current.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    private DataSource createDataSource(JdbcDialect dialect) {
        String id = UUID.randomUUID().toString().replace("-", "");
        return switch (dialect) {
            case H2 -> {
                JdbcDataSource ds = new JdbcDataSource();
                ds.setURL("jdbc:h2:mem:ledger_" + id + ";DB_CLOSE_DELAY=-1");
                yield ds;
            }
            case SQLITE -> {
                SQLiteDataSource ds = new SQLiteDataSource();
                ds.setUrl("jdbc:sqlite:" + tempDir.resolve("ledger_" + id + ".db"));
                yield ds;
            }
            case POSTGRESQL -> throw new UnsupportedOperationException("No live Postgres");
        };
    }

    private static AccountProfile profile(String id, String groupId) {
        return AccountProfile.builder(id, "openai", "acct-1", "gpt-5", Tier.PAID)
                .quotaGroupId(groupId)
                .rpm(100)
                .tpd(100_000)
                .dailyBudgetUsd(10.0)
                .monthlyBudgetUsd(100.0)
                .build();
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void ttlReservationsExpireAndReleaseCleanly(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        assertEquals(dialect, ledger.dialect());
        assertEquals(HeaderMode.CONSERVATIVE, ledger.headerMode());

        AccountProfile p = profile("p1", null);
        TokenEstimate est =
                new TokenEstimate(100, 20, 50, 80, 10, 0.05, 0, "heuristic", 100, 20);

        // Sub-1s TTL is clamped to 1s
        String res1 = ledger.reserve(p, est, Duration.ofMillis(100), T0);
        UsageSnapshot snap1 = ledger.getUsage(p, T0);
        assertEquals(1, snap1.reservedRequestsMinute());
        assertEquals(210, snap1.reservedTokensMinute());
        assertEquals(0.05, snap1.reservedCostUsd(), 1e-9);

        // Still active at +500ms
        clock.advance(Duration.ofMillis(500));
        assertEquals(1, ledger.getUsage(p, clock.instant()).reservedRequestsMinute());

        // Expired at +1000ms
        clock.advance(Duration.ofMillis(500));
        UsageSnapshot expired = ledger.getUsage(p, clock.instant());
        assertEquals(0, expired.reservedRequestsMinute());
        assertEquals(0, expired.reservedTokensMinute());
        assertEquals(0.0, expired.reservedCostUsd(), 1e-9);

        // Explicit release
        String res2 = ledger.reserve(p, est, Duration.ofSeconds(30), clock.instant());
        assertEquals(1, ledger.getUsage(p, clock.instant()).reservedRequestsMinute());
        ledger.releaseReservation(res2);
        ledger.releaseReservation(null);
        ledger.releaseReservation("");
        ledger.releaseReservation(res1);
        assertEquals(0, ledger.getUsage(p, clock.instant()).reservedRequestsMinute());
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void sharedQuotaGroupIdAggregatesAcrossSiblingProfiles(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);

        AccountProfile g1a = profile("p-a", "grp-shared");
        AccountProfile g1b = profile("p-b", "grp-shared");
        AccountProfile other = profile("p-other", null);

        TokenEstimate est =
                new TokenEstimate(100, 0, 50, 100, 0, 0.02, 0, "heuristic", 100, 0);
        CallSpec spec = CallSpec.builder("chat").promptText("hello").build();

        String resA = ledger.reserve(g1a, est, Duration.ofSeconds(30), T0);
        ledger.recordCall(
                g1a,
                spec,
                est,
                ActualUsage.builder(90, 40, T0).costUsd(0.01).build(),
                null,
                resA);

        String resB = ledger.reserve(g1b, est, Duration.ofSeconds(30), T0.plusSeconds(5));
        UsageSnapshot usageB = ledger.getUsage(g1b, T0.plusSeconds(5));
        assertEquals(1, usageB.requestsLastMinute());
        assertEquals(130, usageB.tokensLastMinute());
        assertEquals(0.01, usageB.spendTodayUsd(), 1e-9);
        assertEquals(1, usageB.reservedRequestsMinute());
        assertEquals(200, usageB.reservedTokensMinute());
        assertEquals(0.02, usageB.reservedCostUsd(), 1e-9);

        UsageSnapshot otherUsage = ledger.getUsage(other, T0.plusSeconds(5));
        assertEquals(0, otherUsage.requestsLastMinute());
        assertEquals(0, otherUsage.reservedRequestsMinute());
        ledger.releaseReservation(resB);
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void calibrationEwmaAntiDriftPercentilesAndIgnoresZeroActualInput(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);

        AccountProfile p = profile("p-cal", null);
        CallSpec spec =
                CallSpec.builder("extract")
                        .promptText("data")
                        .thinkingLevel(ThinkingLevel.LOW)
                        .build();

        // Calibrated input is 400, but raw is 200 -> ratio MUST divide by raw (200), not 400!
        TokenEstimate est1 =
                new TokenEstimate(400, 0, 50, 100, 50, 0.01, 5, "calibrated", 200, 0);
        ledger.recordCall(
                p,
                spec,
                est1,
                ActualUsage.builder(300, 100, T0).thinkingTokens(20).build(),
                null,
                null);

        CalibrationStats c1 =
                ledger.getCalibration("openai", "gpt-5", "extract", ThinkingLevel.LOW);
        assertNotNull(c1);
        assertEquals(1, c1.sampleCount());
        assertEquals(1.5, c1.inputRatioEwma(), 1e-9); // 300 / 200 = 1.5
        assertEquals(100, c1.outputTokensP50());
        assertEquals(100, c1.outputTokensP90());
        assertEquals(20, c1.thinkingTokensP50());

        // Second call: raw=200, actual=200 -> obsRatio=1.0 -> EWMA = 0.8*1.5 + 0.2*1.0 = 1.4
        ledger.recordCall(
                p,
                spec,
                est1,
                ActualUsage.builder(200, 200, T0.plusSeconds(1)).thinkingTokens(40).build(),
                null,
                null);
        CalibrationStats c2 =
                ledger.getCalibration("openai", "gpt-5", "extract", ThinkingLevel.LOW);
        assertEquals(2, c2.sampleCount());
        assertEquals(1.4, c2.inputRatioEwma(), 1e-9);
        assertEquals(150, c2.outputTokensP50());
        assertEquals(190, c2.outputTokensP90());
        assertEquals(30, c2.thinkingTokensP50());
        assertEquals(38, c2.thinkingTokensP90());

        // Third call with actualInput == 0: EWMA MUST NOT change!
        ledger.recordCall(
                p,
                spec,
                est1,
                ActualUsage.builder(0, 300, T0.plusSeconds(2)).thinkingTokens(60).build(),
                null,
                null);
        CalibrationStats c3 =
                ledger.getCalibration("openai", "gpt-5", "extract", ThinkingLevel.LOW);
        assertEquals(3, c3.sampleCount());
        assertEquals(1.4, c3.inputRatioEwma(), 1e-9);
        assertEquals(200, c3.outputTokensP50());

        // Missing calibration returns null
        assertNull(ledger.getCalibration("openai", "gpt-5", "unknown", ThinkingLevel.NONE));
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void headerReconciliationRespectsModeAndExpiry(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger conservative = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        AccountProfile p = profile("p-hdr", null);

        // Empty snapshot is ignored
        conservative.reconcileHeaders(p, RateLimitSnapshot.empty(), T0);
        assertNull(conservative.getUsage(p, T0).headerRemainingRpm());

        // Snapshot with retryAfterSec sets resetAtUtc
        RateLimitSnapshot rl =
                RateLimitSnapshot.builder()
                        .remainingRequestsMinute(12)
                        .remainingTokensMinute(3400)
                        .remainingRequestsDay(99)
                        .remainingTokensDay(50000)
                        .retryAfterSec(10.0)
                        .build();
        conservative.reconcileHeaders(p, rl, T0);
        UsageSnapshot snap = conservative.getUsage(p, T0.plusSeconds(5));
        assertEquals(12, snap.headerRemainingRpm());
        assertEquals(3400, snap.headerRemainingTpm());
        assertEquals(99, snap.headerRemainingRpd());
        assertEquals(50000, snap.headerRemainingTpd());
        assertEquals(T0.plusSeconds(10), snap.headerResetAtUtc());

        // Expired once resetAtUtc is reached
        assertNull(conservative.getUsage(p, T0.plusSeconds(10)).headerRemainingRpm());

        // HeaderMode.IGNORE ignores headers completely
        JdbcQuotaLedger ignoreLedger =
                new JdbcQuotaLedger(
                        ds,
                        dialect,
                        clock,
                        HeaderMode.IGNORE,
                        JdbcQuotaLedger.DEFAULT_EWMA_ALPHA,
                        JdbcQuotaLedger.DEFAULT_CALIBRATION_WINDOW,
                        JdbcQuotaLedger.DEFAULT_HEADER_TTL,
                        false);
        ignoreLedger.reconcileHeaders(p, rl, T0);
        assertNull(ignoreLedger.getUsage(p, T0).headerRemainingRpm());
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void circuitBreakerPersistsAcrossDistinctLedgerInstances(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);

        JdbcQuotaLedger ledger1 = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        assertNull(ledger1.getBreaker("p-brk"));

        BreakerStatus opened =
                new BreakerStatus(
                        "p-brk",
                        CircuitState.OPEN,
                        3,
                        ErrorKind.TRANSIENT_RATE_LIMIT,
                        T0.plusSeconds(45),
                        "429 rate limited");
        ledger1.saveBreaker(opened);

        // Distinct instance reading same database
        JdbcQuotaLedger ledger2 = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        BreakerStatus loaded = ledger2.getBreaker("p-brk");
        assertEquals(opened, loaded);

        BreakerStatus closed = BreakerStatus.closed("p-brk");
        ledger2.saveBreaker(closed);
        assertEquals(closed, ledger1.getBreaker("p-brk"));
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void pruneRemovesOldEventsExpiredReservationsAndStaleHeaders(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        AccountProfile p = profile("p-prune", null);
        CallSpec spec = CallSpec.builder("chat").promptText("hi").build();
        TokenEstimate est =
                new TokenEstimate(10, 0, 10, 20, 0, 0.01, 0, "heuristic", 10, 0);

        // Old event at T0, recent event at T0+120s
        ledger.recordCall(p, spec, est, ActualUsage.builder(10, 10, T0).build(), null, null);
        ledger.recordCall(
                p,
                spec,
                est,
                ActualUsage.builder(10, 10, T0.plusSeconds(120)).build(),
                RateLimitSnapshot.builder().remainingRequestsMinute(50).build(),
                null);
        ledger.reserve(p, est, Duration.ofSeconds(10), T0);
        String activeRes = ledger.reserve(p, est, Duration.ofSeconds(300), T0);

        // Prune at T0 + 130s retaining 60s => old event (< T0+70s) removed, recent kept, expired res removed
        int removed = ledger.prune(Duration.ofSeconds(60), T0.plusSeconds(130));
        assertEquals(1, removed);

        UsageSnapshot after = ledger.getUsage(p, T0.plusSeconds(130));
        assertEquals(1, after.requestsLastMinute());
        assertEquals(1, after.reservedRequestsMinute());
        assertEquals(50, after.headerRemainingRpm());
        ledger.releaseReservation(activeRes);

        // After headerTtl (90s from T0+120s = T0+210s + 1s), header is pruned too
        ledger.prune(Duration.ofSeconds(60), T0.plusSeconds(211));
        assertNull(ledger.getUsage(p, T0.plusSeconds(211)).headerRemainingRpm());
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void endToEndWithBudgetRouterAndVirtualThreadsAntiToctou(JdbcDialect dialect) throws Exception {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);

        // rpm = 10, safetyMargin = 0.8 => floor(8.0) = 8 allowed concurrently
        AccountProfile p =
                AccountProfile.builder("p-vt", "openai", "acct-1", "gpt-5", Tier.PAID)
                        .rpm(10)
                        .safetyMargin(0.8)
                        .build();
        BudgetRouter router =
                new BudgetRouter(
                        List.of(p),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.builder().rateLimitPolicy(RateLimitPolicy.FALLBACK).build(),
                        clock);

        CallSpec spec = CallSpec.builder("chat").promptText("hello").build();
        List<RoutingDecision> decisions = new ArrayList<>();
        try (ExecutorService vte = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<RoutingDecision>> tasks = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                tasks.add(() -> router.planCall(spec));
            }
            for (Future<RoutingDecision> f : vte.invokeAll(tasks)) {
                decisions.add(f.get());
            }
        }

        long allowed =
                decisions.stream().filter(d -> d.action() == RoutingAction.ALLOW).count();
        long denied =
                decisions.stream().filter(d -> d.action() == RoutingAction.DENY).count();
        assertEquals(8, allowed);
        assertEquals(12, denied);

        RoutingDecision sampleAllowed =
                decisions.stream()
                        .filter(d -> d.action() == RoutingAction.ALLOW)
                        .findFirst()
                        .orElseThrow();
        router.recordOutcome(
                "p-vt",
                spec,
                sampleAllowed.estimate(),
                ActualUsage.builder(50, 25, clock.instant()).costUsd(0.001).build(),
                null,
                sampleAllowed.reservationId(),
                sampleAllowed.effectiveThinkingLevel());

        UsageSnapshot usage = ledger.getUsage(p, clock.instant());
        assertEquals(1, usage.requestsLastMinute());
        assertEquals(7, usage.reservedRequestsMinute());
    }

    @Test
    void validatesConstructorArgumentsAndWrapsSqlFailures() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:val_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new JdbcQuotaLedger(
                                ds,
                                Clock.systemUTC(),
                                HeaderMode.CONSERVATIVE,
                                0.0,
                                200,
                                Duration.ofSeconds(90)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new JdbcQuotaLedger(
                                ds,
                                Clock.systemUTC(),
                                HeaderMode.CONSERVATIVE,
                                0.2,
                                0,
                                Duration.ofSeconds(90)));

        DataSource brokenDs =
                (DataSource)
                        Proxy.newProxyInstance(
                                JdbcQuotaLedgerTest.class.getClassLoader(),
                                new Class<?>[] {DataSource.class},
                                (proxy, method, args) -> {
                                    throw new SQLException("boom");
                                });
        JdbcQuotaLedger brokenLedger =
                new JdbcQuotaLedger(
                        brokenDs,
                        JdbcDialect.H2,
                        Clock.systemUTC(),
                        HeaderMode.CONSERVATIVE,
                        0.2,
                        200,
                        Duration.ofSeconds(90),
                        false);
        assertThrows(
                JdbcStoreException.class,
                () -> brokenLedger.getBreaker("p1"));
        assertTrue(brokenLedger.dialect() == JdbcDialect.H2);
    }
}
