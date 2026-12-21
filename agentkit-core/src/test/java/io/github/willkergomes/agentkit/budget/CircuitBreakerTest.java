package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CircuitBreakerTest {

    private static final Instant T0 = Instant.parse("2026-06-10T10:00:00Z");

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

    private static AccountProfile profile() {
        return AccountProfile.builder("p1", "openai", "acct", "gpt-5", Tier.PAID).build();
    }

    @Test
    void invalidRequestNeverIncrementsFailureOrOpensBreaker() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger =
                new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        CircuitBreaker breaker =
                new CircuitBreaker(ledger, CircuitBreakerConfig.defaults(), clock);
        AccountProfile p = profile();

        for (int i = 0; i < 5; i++) {
            BreakerStatus s =
                    breaker.recordError(p, ProviderError.of(ErrorKind.INVALID_REQUEST, "bad json"));
            assertEquals(CircuitState.CLOSED, s.state());
            assertEquals(0, s.failureCount());
            assertTrue(breaker.isAvailable(p.profileId()));
        }
    }

    @Test
    void fatalErrorsOpenImmediatelyWithExpectedCooldowns() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        CircuitBreaker breaker =
                new CircuitBreaker(ledger, CircuitBreakerConfig.defaults(), clock);

        AccountProfile pDaily =
                AccountProfile.builder("p-daily", "google", "a1", "gemini-2.5", Tier.FREE).build();
        BreakerStatus sDaily =
                breaker.recordError(
                        pDaily, ProviderError.of(ErrorKind.FATAL_QUOTA_DAILY, "rpd exhausted"));
        assertEquals(CircuitState.OPEN, sDaily.state());
        assertEquals(Instant.parse("2026-06-11T00:00:00Z"), sDaily.openedUntilUtc());

        AccountProfile pSpend =
                AccountProfile.builder("p-spend", "openai", "a2", "gpt-5", Tier.PAID).build();
        Instant farReset = T0.plus(Duration.ofHours(48));
        BreakerStatus sSpend =
                breaker.recordError(
                        pSpend,
                        ProviderError.builder(ErrorKind.FATAL_SPEND_CAP, "spend cap")
                                .resetAtUtc(farReset)
                                .build());
        assertEquals(CircuitState.OPEN, sSpend.state());
        assertEquals(farReset, sSpend.openedUntilUtc());

        AccountProfile pAuth =
                AccountProfile.builder("p-auth", "openai", "a3", "gpt-5", Tier.PAID).build();
        BreakerStatus sAuth =
                breaker.recordError(pAuth, ProviderError.of(ErrorKind.AUTH_ERROR, "401"));
        assertEquals(CircuitState.OPEN, sAuth.state());
        assertEquals(T0.plus(Duration.ofHours(6)), sAuth.openedUntilUtc());

        AccountProfile pMissing =
                AccountProfile.builder("p-404", "openai", "a4", "old-model", Tier.PAID).build();
        BreakerStatus sMissing =
                breaker.recordError(
                        pMissing, ProviderError.of(ErrorKind.MODEL_NOT_FOUND, "404"));
        assertEquals(CircuitState.OPEN, sMissing.state());
        assertEquals(T0.plus(Duration.ofHours(24)), sMissing.openedUntilUtc());
    }

    @Test
    void transientRateLimitAnd5xxTransitionsIncludingHalfOpenProbe() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        CircuitBreakerConfig cfg =
                CircuitBreakerConfig.builder()
                        .failureThreshold(3)
                        .transientFailureThreshold(3)
                        .baseCooldown(Duration.ofSeconds(10))
                        .maxCooldown(Duration.ofSeconds(60))
                        .build();
        CircuitBreaker breaker = new CircuitBreaker(ledger, cfg, clock);
        AccountProfile p = profile();

        // 2 transient errors keep CLOSED
        assertEquals(
                CircuitState.CLOSED,
                breaker.recordError(p, ProviderError.of(ErrorKind.TRANSIENT_RATE_LIMIT, "429"))
                        .state());
        assertEquals(
                CircuitState.CLOSED,
                breaker.recordError(p, ProviderError.of(ErrorKind.TRANSIENT_RATE_LIMIT, "429"))
                        .state());
        assertTrue(breaker.isAvailable(p.profileId()));

        // 3rd opens respecting retryAfter capped by maxCooldown
        BreakerStatus opened =
                breaker.recordError(
                        p,
                        ProviderError.builder(ErrorKind.TRANSIENT_RATE_LIMIT, "429")
                                .retryAfterSec(120.0)
                                .build());
        assertEquals(CircuitState.OPEN, opened.state());
        assertEquals(T0.plusSeconds(60), opened.openedUntilUtc());
        assertFalse(breaker.isAvailable(p.profileId()));

        // Advance past cooldown -> auto HALF_OPEN
        clock.advance(Duration.ofSeconds(60));
        BreakerStatus halfOpen = breaker.getStatus(p.profileId());
        assertEquals(CircuitState.HALF_OPEN, halfOpen.state());
        assertTrue(breaker.isAvailable(p.profileId()));
        assertNull(halfOpen.openedUntilUtc());

        // Failure while HALF_OPEN immediately re-opens on 1st failure
        BreakerStatus reopened =
                breaker.recordError(p, ProviderError.of(ErrorKind.PROVIDER_5XX, "503"));
        assertEquals(CircuitState.OPEN, reopened.state());

        // Advance and succeed -> CLOSED with failureCount reset
        clock.advance(Duration.ofSeconds(120));
        assertEquals(CircuitState.HALF_OPEN, breaker.getStatus(p.profileId()).state());
        BreakerStatus closed = breaker.recordSuccess(p.profileId());
        assertEquals(CircuitState.CLOSED, closed.state());
        assertEquals(0, closed.failureCount());
    }

    @Test
    void networkExponentialCooldownScalesBeyondThreshold() {
        MutableClock clock = new MutableClock(T0);
        InMemoryQuotaLedger ledger = new InMemoryQuotaLedger(clock, HeaderMode.CONSERVATIVE);
        CircuitBreakerConfig cfg =
                CircuitBreakerConfig.builder()
                        .failureThreshold(2)
                        .baseCooldown(Duration.ofSeconds(10))
                        .maxCooldown(Duration.ofSeconds(100))
                        .build();
        CircuitBreaker breaker = new CircuitBreaker(ledger, cfg, clock);
        AccountProfile p = profile();

        assertEquals(
                CircuitState.CLOSED,
                breaker.recordError(p, ProviderError.of(ErrorKind.NETWORK, "timeout")).state());
        BreakerStatus open1 =
                breaker.recordError(p, ProviderError.of(ErrorKind.NETWORK, "timeout"));
        assertEquals(CircuitState.OPEN, open1.state());
        assertEquals(T0.plusSeconds(10), open1.openedUntilUtc());

        // Another failure increments exponent: 10 * 2^1 = 20s
        BreakerStatus open2 =
                breaker.recordError(p, ProviderError.of(ErrorKind.NETWORK, "timeout"));
        assertEquals(T0.plusSeconds(20), open2.openedUntilUtc());
    }
}
