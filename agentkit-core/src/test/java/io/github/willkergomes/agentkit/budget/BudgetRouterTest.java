package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class BudgetRouterTest {

    private static final Instant T0 = Instant.parse("2026-06-10T12:00:00Z");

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

    @Test
    void modalityPrioritySortingSelectsPreferredModalityTarget() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        AccountProfile textFirst =
                AccountProfile.builder("p-text", "openai", "a1", "gpt-5-mini", Tier.PAID)
                        .priority(0)
                        .modalityPriorities(Map.of(Modality.TEXT, 0, Modality.MULTIMODAL, 10))
                        .supportsVision(true)
                        .build();
        AccountProfile mmFirst =
                AccountProfile.builder("p-mm", "google", "a2", "gemini-2.5", Tier.PAID)
                        .priority(5)
                        .modalityPriorities(Map.of(Modality.TEXT, 10, Modality.MULTIMODAL, 0))
                        .supportsVision(true)
                        .build();

        BudgetRouter router =
                new BudgetRouter(
                        List.of(textFirst, mmFirst),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.defaults(),
                        clock);

        RoutingDecision textDec =
                router.planCall(CallSpec.builder("chat").promptText("hi").build());
        assertEquals(RoutingAction.ALLOW, textDec.action());
        assertEquals("p-text", textDec.profile().profileId());

        RoutingDecision mmDec =
                router.planCall(
                        CallSpec.builder("vision")
                                .promptText("describe")
                                .mediaItems(List.of(MediaItem.image(256, 256)))
                                .build());
        assertEquals(RoutingAction.ALLOW, mmDec.action());
        assertEquals("p-mm", mmDec.profile().profileId());
    }

    @Test
    void virtualThreadsConcurrentReservationAntiToctou() throws Exception {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        // rpm = 10, safetyMargin = 0.8 => floor(8.0) = 8 allowed concurrently
        AccountProfile p =
                AccountProfile.builder("p-rpm", "openai", "a1", "gpt-5", Tier.PAID)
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
        int totalThreads = 20;
        List<RoutingDecision> decisions = new ArrayList<>();
        try (ExecutorService vte = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<RoutingDecision>> tasks = new ArrayList<>();
            for (int i = 0; i < totalThreads; i++) {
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
        assertEquals(8L, allowed);
        assertEquals(12L, denied);
    }

    @Test
    void thinkingDowngradeFallbackWaitDeferBatchAndDeny() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);

        AccountProfile costly =
                AccountProfile.builder("p-costly", "openai", "a1", "gpt-5", Tier.PAID)
                        .priority(0)
                        .supportsThinking(true)
                        .supportsBatchApi(true)
                        .inputCostPer1m(1.0)
                        .outputCostPer1m(1.0)
                        .thinkingCostPer1m(100.0) // HIGH (4096) costs ~0.41 USD, NONE costs ~0.001 USD
                        .rpm(2)
                        .safetyMargin(1.0)
                        .build();
        AccountProfile freeAlt =
                AccountProfile.builder("p-free", "google", "a2", "gemini", Tier.FREE)
                        .priority(1)
                        .rpm(2)
                        .safetyMargin(1.0)
                        .build();

        BudgetRouter router =
                new BudgetRouter(
                        List.of(costly, freeAlt),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.defaults(),
                        clock);

        // Downgrade HIGH -> NONE to stay under maxCostUsd=0.01
        CallSpec downgradeSpec =
                CallSpec.builder("reason")
                        .promptText("solve")
                        .thinkingLevel(ThinkingLevel.HIGH)
                        .maxCostUsd(0.01)
                        .build();
        RoutingDecision dgDec = router.planCall(downgradeSpec);
        assertEquals(RoutingAction.DOWNGRADE, dgDec.action());
        assertEquals(ThinkingLevel.NONE, dgDec.effectiveThinkingLevel());
        assertNotNull(dgDec.reservationId());

        // Record outcome -> frees reservation and records call
        router.recordOutcome(
                "p-costly",
                downgradeSpec,
                dgDec.estimate(),
                ActualUsage.builder(5, 20, T0).costUsd(0.001).build(),
                null,
                dgDec.reservationId(),
                dgDec.effectiveThinkingLevel());

        // Second call allowed on costly, saturating its rpm=2
        RoutingDecision allow2 =
                router.planCall(CallSpec.builder("chat").promptText("hi").build());
        assertEquals(RoutingAction.ALLOW, allow2.action());

        // Third call: same_tier_fallback_then_wait crosses from PAID (costly, saturated) to FREE (freeAlt),
        // but costly's wait is ~60s > maxWait (30s), so it falls back to freeAlt!
        RoutingDecision fbDec =
                router.planCall(CallSpec.builder("chat").promptText("hi").build());
        assertEquals(RoutingAction.FALLBACK, fbDec.action());
        assertEquals("p-free", fbDec.profile().profileId());

        // With maxWait=70s and WAIT policy, waits on costly
        BudgetRouter waitRouter =
                new BudgetRouter(
                        List.of(costly),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.builder()
                                .rateLimitPolicy(RateLimitPolicy.WAIT)
                                .maxWait(Duration.ofSeconds(70))
                                .build(),
                        clock);
        RoutingDecision waitDec =
                waitRouter.planCall(CallSpec.builder("chat").promptText("hi").build());
        assertEquals(RoutingAction.WAIT, waitDec.action());
        assertTrue(waitDec.waitSeconds() >= 59.0);

        // Defer batch when maxWait=10s and allowBatchDefer=true and maxCost cannot be met
        CallSpec batchSpec =
                CallSpec.builder("batch")
                        .promptText("hi")
                        .thinkingLevel(ThinkingLevel.HIGH)
                        .allowDowngrade(false)
                        .maxCostUsd(0.00001)
                        .allowBatchDefer(true)
                        .build();
        RoutingDecision batchDec = router.planCall(batchSpec);
        assertEquals(RoutingAction.FALLBACK, batchDec.action());
        assertNotNull(batchDec.reservationId());
        // freeAlt has 0 cost so it actually falls back to freeAlt unless freeAlt is disabled; test single-profile batch defer:
        BudgetRouter singleCostly =
                new BudgetRouter(
                        List.of(costly),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.builder().maxWait(Duration.ofSeconds(5)).build(),
                        clock);
        RoutingDecision deferDec = singleCostly.planCall(batchSpec);
        assertEquals(RoutingAction.DEFER_BATCH, deferDec.action());
        assertNull(deferDec.reservationId());

        // Without allowBatchDefer -> DENY
        RoutingDecision denyDec =
                singleCostly.planCall(
                        CallSpec.builder("batch")
                                .promptText("hi")
                                .thinkingLevel(ThinkingLevel.HIGH)
                                .allowDowngrade(false)
                                .maxCostUsd(0.00001)
                                .allowBatchDefer(false)
                                .build());
        assertEquals(RoutingAction.DENY, denyDec.action());
    }

    @Test
    void quotaGroupIdSharingAndFatalErrorPropagationAndPacerRollback() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);

        AccountProfile g1 =
                AccountProfile.builder("g-1", "google", "acct-1", "gemini-pro", Tier.FREE)
                        .priority(0)
                        .quotaGroupId("grp-free")
                        .rpd(2)
                        .safetyMargin(1.0)
                        .build();
        AccountProfile g2 =
                AccountProfile.builder("g-2", "google", "acct-1", "gemini-flash", Tier.FREE)
                        .priority(1)
                        .quotaGroupId("grp-free")
                        .rpd(2)
                        .safetyMargin(1.0)
                        .build();

        BudgetRouter router =
                new BudgetRouter(
                        List.of(g1, g2),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.builder().minInterval(Duration.ofSeconds(10)).build(),
                        clock);

        CallSpec spec = CallSpec.builder("chat").promptText("ping").build();
        RoutingDecision d1 = router.planCall(spec);
        assertEquals(RoutingAction.ALLOW, d1.action());
        assertEquals("g-1", d1.profile().profileId());

        // Pacer blocks immediate second call
        RoutingDecision paced = router.planCall(spec);
        assertEquals(RoutingAction.WAIT, paced.action());
        assertEquals(10.0, paced.waitSeconds(), 0.01);

        // MODEL_NOT_FOUND rolls back pacer so next call can run immediately on g-2
        router.recordError(
                "g-1",
                ProviderError.of(ErrorKind.MODEL_NOT_FOUND, "retired"),
                d1.reservationId());
        RoutingDecision d2 = router.planCall(spec);
        assertEquals(RoutingAction.FALLBACK, d2.action());
        assertEquals("g-2", d2.profile().profileId());

        // Record outcome on g-2 -> shared quotaGroupId usage increments for both g-1 and g-2
        router.recordOutcome(
                "g-2",
                spec,
                d2.estimate(),
                ActualUsage.builder(5, 10, T0).build(),
                null,
                d2.reservationId(),
                ThinkingLevel.NONE);
        assertEquals(1, ledger.getUsage(g1, T0).requestsToday());
        assertEquals(1, ledger.getUsage(g2, T0).requestsToday());

        // FATAL_QUOTA_DAILY propagates to sibling in same quotaGroupId
        clock.advance(Duration.ofSeconds(15));
        RoutingDecision d3 = router.planCall(spec);
        assertEquals(RoutingAction.FALLBACK, d3.action());
        router.recordError(
                "g-2",
                ProviderError.of(ErrorKind.FATAL_QUOTA_DAILY, "rpd hit"),
                d3.reservationId());
        assertEquals(CircuitState.OPEN, router.circuitBreaker().getStatus("g-1").state());
        assertEquals(CircuitState.OPEN, router.circuitBreaker().getStatus("g-2").state());

        assertThrows(
                IllegalArgumentException.class,
                () -> router.recordError("missing", ProviderError.of(ErrorKind.NETWORK, "err"), null));
    }

    @Test
    void headerModeModesAndPruningWorkCorrectly() {
        MutableClock clock = new MutableClock(T0);
        AccountProfile p =
                AccountProfile.builder("p1", "openai", "a1", "gpt-5", Tier.PAID)
                        .rpm(100)
                        .safetyMargin(1.0)
                        .build();

        // AUTHORITATIVE mode trusts provider header remaining=0 over local 100
        InMemoryQuotaLedger authLedger = new InMemoryQuotaLedger(clock, HeaderMode.AUTHORITATIVE);
        authLedger.reconcileHeaders(
                p,
                RateLimitSnapshot.builder()
                        .remainingRequestsMinute(0)
                        .resetAtUtc(T0.plusSeconds(12))
                        .build(),
                T0);
        BudgetRouter authRouter =
                new BudgetRouter(
                        List.of(p),
                        authLedger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.builder().maxWait(Duration.ofSeconds(20)).build(),
                        clock);
        RoutingDecision wait = authRouter.planCall(CallSpec.builder("chat").promptText("hi").build());
        assertEquals(RoutingAction.WAIT, wait.action());
        assertEquals(12.0, wait.waitSeconds(), 0.1);

        // IGNORE mode ignores header snapshot
        InMemoryQuotaLedger ignoreLedger = new InMemoryQuotaLedger(clock, HeaderMode.IGNORE);
        ignoreLedger.reconcileHeaders(
                p, RateLimitSnapshot.builder().remainingRequestsMinute(0).build(), T0);
        assertNull(ignoreLedger.getUsage(p, T0).headerRemainingRpm());

        // Prune deletes old events
        CallSpec spec = CallSpec.builder("chat").promptText("hi").build();
        TokenEstimate est = new DefaultTokenEstimator().estimate(spec, p);
        authLedger.recordCall(
                p, spec, est, ActualUsage.builder(5, 5, T0.minus(Duration.ofDays(40))).build(), null, null);
        assertEquals(1, authLedger.prune(Duration.ofDays(35), T0));
    }
}
