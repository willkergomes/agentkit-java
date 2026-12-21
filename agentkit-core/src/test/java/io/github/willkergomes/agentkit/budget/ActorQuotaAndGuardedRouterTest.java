package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;

class ActorQuotaAndGuardedRouterTest {

    private static final Instant T0 = Instant.parse("2026-06-10T14:00:00Z");

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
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

    private static PlanRegistry registry() {
        ActorQuotaPolicy free =
                ActorQuotaPolicy.builder("free")
                        .requestsPerMinute(2)
                        .textRequestsPerDay(2)
                        .multimodalRequestsPerDay(2)
                        .multimodalRequestsPerScope(1)
                        .estimatedTokensPerDay(10_000)
                        .dailyBudgetUsd(1.0)
                        .build();
        ActorQuotaPolicy staff = ActorQuotaPolicy.builder("staff").unlimited(true).build();
        ActorQuotaPolicy tightTokens =
                ActorQuotaPolicy.builder("tight_tok").estimatedTokensPerDay(50).build();
        ActorQuotaPolicy tightBudget =
                ActorQuotaPolicy.builder("tight_usd").dailyBudgetUsd(0.0001).build();
        return new PlanRegistry(
                Map.of(
                        "free", free,
                        "staff", staff,
                        "tight_tok", tightTokens,
                        "tight_usd", tightBudget),
                "free");
    }

    private static AccountProfile providerProfile() {
        return AccountProfile.builder("p1", "openai", "acct", "gpt-5", Tier.PAID)
                .rpm(100)
                .rpd(100)
                .supportsVision(true)
                .inputCostPer1m(2.0)
                .outputCostPer1m(8.0)
                .build();
    }

    @Test
    void unlimitedPlanBypassesAllActorLimits() {
        MutableClock clock = new MutableClock(T0);
        InMemoryActorQuotaStore actorStore = new InMemoryActorQuotaStore(clock);
        ActorQuotaGuard guard = new ActorQuotaGuard(actorStore, registry(), clock);

        for (int i = 0; i < 10; i++) {
            ActorQuotaDecision dec =
                    guard.checkAndReserve(
                            "admin-1", "staff", "scope-1", Modality.MULTIMODAL, 999_999, 50.0,
                            true, Duration.ofSeconds(60));
            assertTrue(dec.allowed());
            assertNull(dec.reservationId());
        }
    }

    @Test
    void enforcesRpmTextRpdMultimodalRpdScopeTokensAndBudgetLimits() {
        MutableClock clock = new MutableClock(T0);
        InMemoryActorQuotaStore actorStore = new InMemoryActorQuotaStore(clock);
        ActorQuotaGuard guard = new ActorQuotaGuard(actorStore, registry(), clock);

        // Scope multimodal limit = 1
        ActorQuotaDecision mm1 =
                guard.checkAndReserve(
                        "u1", "free", "case-A", Modality.MULTIMODAL, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertTrue(mm1.allowed());
        guard.recordUsage("u1", "case-A", Modality.MULTIMODAL, 100, 0.01, mm1.reservationId(), T0);

        ActorQuotaDecision mmScopeDenied =
                guard.checkAndReserve(
                        "u1", "free", "case-A", Modality.MULTIMODAL, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertFalse(mmScopeDenied.allowed());
        assertTrue(mmScopeDenied.reason().startsWith("actor_multimodal_scope_exceeded"));

        // Different scope hits RPM=2 after 1 more call (1 from mm1 + 1 now = 2)
        ActorQuotaDecision mm2 =
                guard.checkAndReserve(
                        "u1", "free", "case-B", Modality.MULTIMODAL, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertTrue(mm2.allowed());
        guard.recordUsage("u1", "case-B", Modality.MULTIMODAL, 100, 0.01, mm2.reservationId(), T0);

        // 3rd call within minute hits RPM=2
        ActorQuotaDecision rpmDenied =
                guard.checkAndReserve(
                        "u1", "free", "case-C", Modality.TEXT, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertFalse(rpmDenied.allowed());
        assertTrue(rpmDenied.reason().startsWith("actor_rpm_exceeded"));
        assertTrue(rpmDenied.retryAfterSec() >= 59.0);

        // Advance 61s: RPM resets, now test multimodal RPD=2
        clock.current = T0.plusSeconds(61);
        ActorQuotaDecision mmRpdDenied =
                guard.checkAndReserve(
                        "u1", "free", "case-C", Modality.MULTIMODAL, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertFalse(mmRpdDenied.allowed());
        assertTrue(mmRpdDenied.reason().startsWith("actor_multimodal_rpd_exceeded"));

        // Text RPD=2
        ActorQuotaDecision t1 =
                guard.checkAndReserve(
                        "u1", "free", null, Modality.TEXT, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertTrue(t1.allowed());
        guard.recordUsage("u1", null, Modality.TEXT, 100, 0.01, t1.reservationId(), clock.current);

        ActorQuotaDecision t2 =
                guard.checkAndReserve(
                        "u1", "free", null, Modality.TEXT, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertTrue(t2.allowed());
        guard.recordUsage("u1", null, Modality.TEXT, 100, 0.01, t2.reservationId(), clock.current);

        clock.current = clock.current.plusSeconds(61);
        ActorQuotaDecision textDenied =
                guard.checkAndReserve(
                        "u1", "free", null, Modality.TEXT, 100, 0.01, true,
                        Duration.ofSeconds(60));
        assertFalse(textDenied.allowed());
        assertTrue(textDenied.reason().startsWith("actor_text_rpd_exceeded"));

        // Token and budget limits
        ActorQuotaDecision tokDenied =
                guard.checkAndReserve(
                        "u2", "tight_tok", null, Modality.TEXT, 100, 0.0, true,
                        Duration.ofSeconds(60));
        assertFalse(tokDenied.allowed());
        assertTrue(tokDenied.reason().startsWith("actor_tokens_per_day_exceeded"));

        ActorQuotaDecision usdDenied =
                guard.checkAndReserve(
                        "u2", "tight_usd", null, Modality.TEXT, 10, 0.01, true,
                        Duration.ofSeconds(60));
        assertFalse(usdDenied.allowed());
        assertTrue(usdDenied.reason().startsWith("actor_daily_budget_exceeded"));

        // Strict plan lookup throws on unknown plan
        assertThrows(NoSuchElementException.class, () -> registry().resolveStrict("missing"));
        // Prune cleans old events
        actorStore.recordUsage(
                "old", null, Modality.TEXT, 10, 0.0, null, T0.minus(Duration.ofDays(40)));
        assertEquals(1, actorStore.prune(Duration.ofDays(35), T0));
    }

    @Test
    void denyActorQuotaNeverMutatesBreakerAndReservationsReleaseOnDenyOrError() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        InMemoryActorQuotaStore actorStore = new InMemoryActorQuotaStore(clock);
        AccountProfile profile = providerProfile();
        BudgetRouter router =
                new BudgetRouter(
                        List.of(profile),
                        ledger,
                        new DefaultTokenEstimator(),
                        null,
                        RouterConfig.defaults(),
                        clock);
        ActorQuotaGuard guard = new ActorQuotaGuard(actorStore, registry(), clock);
        GuardedBudgetRouter guarded = new GuardedBudgetRouter(router, guard);

        CallSpec spec = CallSpec.builder("chat").promptText("hello").build();

        // 1) Provider error after admission releases BOTH actor and provider reservations
        GuardedRoutingDecision ok = guarded.planCall(spec, "user-1", "free", null);
        assertEquals(RoutingAction.ALLOW, ok.action());
        assertNotNull(ok.actorDecision().reservationId());
        assertNotNull(ok.routing().reservationId());

        guarded.recordError(ok, ProviderError.of(ErrorKind.PROVIDER_5XX, "502"));
        ActorUsageSnapshot actorAfterErr =
                actorStore.getUsage("user-1", null, T0.minus(Duration.ofHours(1)), T0);
        assertEquals(0, actorAfterErr.reservedRequestsMinute());
        assertEquals(0, ledger.getUsage(profile, T0).reservedRequestsMinute());

        // 2) When BudgetRouter denies (e.g. missing video capability), actor reservation is released immediately
        CallSpec videoSpec = CallSpec.builder("vid").requiresVideo(true).build();
        GuardedRoutingDecision routerDenied = guarded.planCall(videoSpec, "user-1", "free", null);
        assertEquals(RoutingAction.DENY, routerDenied.action());
        assertNull(routerDenied.actorDecision().reservationId());
        ActorUsageSnapshot actorAfterDeny =
                actorStore.getUsage("user-1", null, T0.minus(Duration.ofHours(1)), T0);
        assertEquals(0, actorAfterDeny.reservedRequestsMinute());

        // 3) Exhaust actor quota -> DENY_ACTOR_QUOTA NEVER mutates provider CircuitBreaker
        GuardedRoutingDecision d1 = guarded.planCall(spec, "user-2", "free", null);
        guarded.recordOutcome(
                d1, spec, ActualUsage.builder(5, 10, T0).costUsd(0.001).build(), null);
        GuardedRoutingDecision d2 = guarded.planCall(spec, "user-2", "free", null);
        guarded.recordOutcome(
                d2, spec, ActualUsage.builder(5, 10, T0).costUsd(0.001).build(), null);

        GuardedRoutingDecision actorDenied = guarded.planCall(spec, "user-2", "free", null);
        assertEquals(RoutingAction.DENY_ACTOR_QUOTA, actorDenied.action());
        assertEquals(0, router.circuitBreaker().getStatus("p1").failureCount());
        assertEquals(CircuitState.CLOSED, router.circuitBreaker().getStatus("p1").state());
        assertThrows(
                IllegalStateException.class,
                () -> guarded.recordError(actorDenied, ProviderError.of(ErrorKind.NETWORK, "x")));
    }
}
