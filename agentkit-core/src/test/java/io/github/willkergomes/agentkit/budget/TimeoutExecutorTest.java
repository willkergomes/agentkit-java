package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TimeoutExecutorTest {

    @Test
    void returnsValueWhenCompletedWithinTimeout() {
        try (TimeoutExecutor exec = new TimeoutExecutor(Duration.ofSeconds(2))) {
            TimeoutResult<String> res = exec.run(() -> "ok");
            assertEquals("ok", res.value());
            assertFalse(res.timedOut());
            assertFalse(res.usedFallback());
            assertTrue(res.elapsedMs() >= 0L);
        }
    }

    @Test
    void timesOutWithoutFallbackReturningNull() {
        try (TimeoutExecutor exec = new TimeoutExecutor(Duration.ofMillis(20))) {
            TimeoutResult<String> res =
                    exec.run(
                            () -> {
                                Thread.sleep(500);
                                return "late";
                            });
            assertNull(res.value());
            assertTrue(res.timedOut());
            assertFalse(res.usedFallback());
        }
    }

    @Test
    void timesOutWithFallbackInvokingDeterministicFallback() {
        try (TimeoutExecutor exec = new TimeoutExecutor()) {
            TimeoutResult<String> res =
                    exec.run(
                            () -> {
                                Thread.sleep(500);
                                return "late";
                            },
                            Duration.ofMillis(20),
                            () -> "fallback-value");
            assertEquals("fallback-value", res.value());
            assertTrue(res.timedOut());
            assertTrue(res.usedFallback());
        }
    }

    @Test
    void zeroTimeoutBypassesExecutorAndRunsDirectly() {
        try (TimeoutExecutor exec = new TimeoutExecutor()) {
            TimeoutResult<Integer> res = exec.run(() -> 42, Duration.ZERO);
            assertEquals(42, res.value());
            assertFalse(res.timedOut());
            assertFalse(res.usedFallback());
        }
    }

    @Test
    void propagatesRuntimeExceptionAndRejectsNegativeTimeout() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new TimeoutExecutor(Duration.ofMillis(-1)));
        try (TimeoutExecutor exec = new TimeoutExecutor(Duration.ofSeconds(1))) {
            assertThrows(
                    ProviderCallException.class,
                    () ->
                            exec.run(
                                    () -> {
                                        throw new ProviderCallException(
                                                ProviderError.of(ErrorKind.NETWORK, "boom"));
                                    }));
        }
    }
}
