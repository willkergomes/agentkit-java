package io.github.willkergomes.agentkit.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.willkergomes.agentkit.budget.AccountProfile;
import io.github.willkergomes.agentkit.budget.ActorQuotaGuard;
import io.github.willkergomes.agentkit.budget.ActorQuotaPolicy;
import io.github.willkergomes.agentkit.budget.ActorUsageSnapshot;
import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.BudgetRouter;
import io.github.willkergomes.agentkit.budget.CallSpec;
import io.github.willkergomes.agentkit.budget.CircuitBreaker;
import io.github.willkergomes.agentkit.budget.CircuitBreakerConfig;
import io.github.willkergomes.agentkit.budget.CircuitState;
import io.github.willkergomes.agentkit.budget.DefaultTokenEstimator;
import io.github.willkergomes.agentkit.budget.ErrorKind;
import io.github.willkergomes.agentkit.budget.GuardedBudgetRouter;
import io.github.willkergomes.agentkit.budget.GuardedRoutingDecision;
import io.github.willkergomes.agentkit.budget.HeaderMode;
import io.github.willkergomes.agentkit.budget.MediaItem;
import io.github.willkergomes.agentkit.budget.Modality;
import io.github.willkergomes.agentkit.budget.PlanRegistry;
import io.github.willkergomes.agentkit.budget.ProviderError;
import io.github.willkergomes.agentkit.budget.QuotaWindows;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.budget.Tier;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;

class JdbcActorQuotaStoreTest {

    private static final Instant T0 = Instant.parse("2026-06-10T14:00:00Z");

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
                ds.setURL("jdbc:h2:mem:actor_" + id + ";DB_CLOSE_DELAY=-1");
                yield ds;
            }
            case SQLITE -> {
                SQLiteDataSource ds = new SQLiteDataSource();
                ds.setUrl("jdbc:sqlite:" + tempDir.resolve("actor_" + id + ".db"));
                yield ds;
            }
            case POSTGRESQL -> throw new UnsupportedOperationException("No live Postgres");
        };
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void tracksRpmDailyModalitiesAndScopeIsolation(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcActorQuotaStore store = new JdbcActorQuotaStore(ds, clock);
        assertEquals(dialect, store.dialect());

        Instant dayStart = QuotaWindows.dayStartUtc(ZoneOffset.UTC, T0);

        // Yesterday multimodal event in scope-1 counts toward scope lifetime, NOT today
        store.recordUsage(
                "u1", "scope-1", Modality.MULTIMODAL, 500, 0.05, null, T0.minus(Duration.ofDays(1)));
        // Today text and multimodal events
        store.recordUsage("u1", "scope-1", Modality.TEXT, 200, 0.01, null, T0.minusSeconds(30));
        store.recordUsage("u1", "scope-2", Modality.MULTIMODAL, 300, 0.02, null, T0.minusSeconds(10));
        // Another actor must not leak
        store.recordUsage("u2", "scope-1", Modality.MULTIMODAL, 999, 1.0, null, T0.minusSeconds(5));

        ActorUsageSnapshot snapScope1 = store.getUsage("u1", "scope-1", dayStart, T0);
        assertEquals(2, snapScope1.requestsLastMinute());
        assertEquals(T0.minusSeconds(30), snapScope1.oldestMinuteEventUtc());
        assertEquals(1, snapScope1.textRequestsToday());
        assertEquals(1, snapScope1.multimodalRequestsToday());
        assertEquals(1, snapScope1.multimodalRequestsInScope());
        assertEquals(500, snapScope1.tokensToday());
        assertEquals(0.03, snapScope1.spendTodayUsd(), 1e-9);

        // Null scope returns 0 for multimodalRequestsInScope
        ActorUsageSnapshot snapNullScope = store.getUsage("u1", null, dayStart, T0);
        assertEquals(0, snapNullScope.multimodalRequestsInScope());
        assertEquals(0, snapNullScope.reservedMultimodalInScope());
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void atomicRecordUsageReleasesReservationAndExpiryIsEnforced(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcActorQuotaStore store = new JdbcActorQuotaStore(ds, clock);
        Instant dayStart = QuotaWindows.dayStartUtc(ZoneOffset.UTC, T0);

        String r1 = store.reserve("u1", "case-1", Modality.MULTIMODAL, 400, 0.04, Duration.ofSeconds(30), T0);
        String r2 = store.reserve("u1", "case-1", Modality.TEXT, 100, 0.01, Duration.ofMillis(200), T0);
        assertNotNull(r2);

        ActorUsageSnapshot active = store.getUsage("u1", "case-1", dayStart, T0);
        assertEquals(2, active.reservedRequestsMinute());
        assertEquals(1, active.reservedTextToday());
        assertEquals(1, active.reservedMultimodalToday());
        assertEquals(1, active.reservedMultimodalInScope());
        assertEquals(500, active.reservedTokensToday());
        assertEquals(0.05, active.reservedCostUsd(), 1e-9);

        // r2 TTL clamped to 1s; at +1s r2 expires
        clock.advance(Duration.ofSeconds(1));
        ActorUsageSnapshot afterExpiry = store.getUsage("u1", "case-1", dayStart, clock.instant());
        assertEquals(1, afterExpiry.reservedRequestsMinute());

        // Atomic recordUsage clears r1 and inserts event
        store.recordUsage("u1", "case-1", Modality.MULTIMODAL, 350, 0.035, r1, clock.instant());
        ActorUsageSnapshot afterRecord = store.getUsage("u1", "case-1", dayStart, clock.instant());
        assertEquals(0, afterRecord.reservedRequestsMinute());
        assertEquals(1, afterRecord.multimodalRequestsToday());
        assertEquals(1, afterRecord.multimodalRequestsInScope());
        assertEquals(350, afterRecord.tokensToday());

        // Release reservation handles null/empty cleanly
        String r3 = store.reserve("u1", "case-2", Modality.TEXT, 50, 0.005, Duration.ofSeconds(20), clock.instant());
        assertEquals(1, store.getUsage("u1", "case-2", dayStart, clock.instant()).reservedRequestsMinute());
        store.releaseReservation(r3);
        store.releaseReservation(null);
        store.releaseReservation("");
        assertEquals(0, store.getUsage("u1", "case-2", dayStart, clock.instant()).reservedRequestsMinute());
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void pruneRemovesOldEventsAndExpiredReservations(JdbcDialect dialect) {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);
        JdbcActorQuotaStore store = new JdbcActorQuotaStore(ds, clock);
        Instant dayStart = QuotaWindows.dayStartUtc(ZoneOffset.UTC, T0);

        store.recordUsage("u1", "s1", Modality.TEXT, 100, 0.01, null, T0);
        store.recordUsage("u1", "s1", Modality.TEXT, 200, 0.02, null, T0.plusSeconds(120));
        store.reserve("u1", "s1", Modality.TEXT, 50, 0.01, Duration.ofSeconds(10), T0);
        String activeRes = store.reserve("u1", "s1", Modality.TEXT, 50, 0.01, Duration.ofSeconds(300), T0);

        int removed = store.prune(Duration.ofSeconds(60), T0.plusSeconds(130));
        assertEquals(1, removed);

        ActorUsageSnapshot snap = store.getUsage("u1", "s1", dayStart, T0.plusSeconds(130));
        assertEquals(1, snap.requestsLastMinute());
        assertEquals(1, snap.reservedRequestsMinute());
        store.releaseReservation(activeRes);
    }

    @ParameterizedTest
    @EnumSource(
            value = JdbcDialect.class,
            names = {"H2", "SQLITE"})
    void endToEndWithGuardedBudgetRouterAndVirtualThreads(JdbcDialect dialect) throws Exception {
        MutableClock clock = new MutableClock(T0);
        DataSource ds = createDataSource(dialect);

        // Share the SAME database across JdbcQuotaLedger and JdbcActorQuotaStore (even SQLite WAL file!)
        JdbcQuotaLedger ledger = new JdbcQuotaLedger(ds, clock, HeaderMode.CONSERVATIVE);
        JdbcActorQuotaStore actorStore = new JdbcActorQuotaStore(ds, clock);

        AccountProfile profile =
                AccountProfile.builder("p1", "openai", "acct", "gpt-5", Tier.PAID)
                        .rpm(100)
                        .rpd(100)
                        .supportsVision(true)
                        .inputCostPer1m(2.0)
                        .outputCostPer1m(8.0)
                        .build();
        CircuitBreaker breaker =
                new CircuitBreaker(ledger, CircuitBreakerConfig.defaults(), clock);
        BudgetRouter router =
                new BudgetRouter(
                        List.of(profile),
                        ledger,
                        new DefaultTokenEstimator(),
                        breaker,
                        RouterConfig.defaults(),
                        clock);

        ActorQuotaPolicy free =
                ActorQuotaPolicy.builder("free")
                        .requestsPerMinute(3)
                        .textRequestsPerDay(10)
                        .multimodalRequestsPerDay(2)
                        .multimodalRequestsPerScope(1)
                        .estimatedTokensPerDay(100_000)
                        .dailyBudgetUsd(5.0)
                        .build();
        PlanRegistry plans = new PlanRegistry(Map.of("free", free), "free");
        ActorQuotaGuard guard = new ActorQuotaGuard(actorStore, plans, clock);
        GuardedBudgetRouter guarded = new GuardedBudgetRouter(router, guard);

        // Concurrent Virtual Threads for actor "u-vt" with RPM=3 => exactly 3 allowed, 7 denied
        CallSpec textSpec = CallSpec.builder("chat").promptText("hello").build();
        List<GuardedRoutingDecision> vtDecisions = new ArrayList<>();
        try (ExecutorService vte = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<GuardedRoutingDecision>> tasks = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                tasks.add(() -> guarded.planCall(textSpec, "u-vt", "free", "thread-1"));
            }
            for (Future<GuardedRoutingDecision> f : vte.invokeAll(tasks)) {
                vtDecisions.add(f.get());
            }
        }

        long allowedCount =
                vtDecisions.stream()
                        .filter(d -> d.routing().action() == RoutingAction.ALLOW)
                        .count();
        long actorDeniedCount =
                vtDecisions.stream()
                        .filter(d -> d.routing().action() == RoutingAction.DENY_ACTOR_QUOTA)
                        .count();
        assertEquals(3, allowedCount);
        assertEquals(7, actorDeniedCount);

        // DENY_ACTOR_QUOTA NEVER mutates provider circuit breaker
        assertNull(ledger.getBreaker("p1"));

        // Provider error releases actor reservation cleanly
        CallSpec mmSpec =
                CallSpec.builder("vision")
                        .promptText("inspect")
                        .mediaItems(List.of(MediaItem.image(256, 256)))
                        .build();
        GuardedRoutingDecision mmDec = guarded.planCall(mmSpec, "u-err", "free", "scope-err");
        assertEquals(RoutingAction.ALLOW, mmDec.routing().action());
        guarded.recordError(
                mmDec,
                ProviderError.builder(ErrorKind.PROVIDER_5XX, "unavailable")
                        .statusCode(503)
                        .build());

        ActorUsageSnapshot errSnap =
                actorStore.getUsage(
                        "u-err", "scope-err", QuotaWindows.dayStartUtc(ZoneOffset.UTC, T0), T0);
        assertEquals(0, errSnap.reservedRequestsMinute());
        assertEquals(CircuitState.CLOSED, ledger.getBreaker("p1").state());
        assertEquals(1, ledger.getBreaker("p1").failureCount());

        // Successful outcome records both provider call and actor usage
        GuardedRoutingDecision okDec = guarded.planCall(mmSpec, "u-ok", "free", "scope-ok");
        assertEquals(RoutingAction.ALLOW, okDec.routing().action());
        guarded.recordOutcome(
                okDec,
                mmSpec,
                ActualUsage.builder(120, 40, T0).costUsd(0.002).build(),
                null);
        GuardedRoutingDecision secondScopeDenied =
                guarded.planCall(mmSpec, "u-ok", "free", "scope-ok");
        assertFalse(secondScopeDenied.actorDecision().allowed());
        assertEquals(RoutingAction.DENY_ACTOR_QUOTA, secondScopeDenied.routing().action());
    }
}
