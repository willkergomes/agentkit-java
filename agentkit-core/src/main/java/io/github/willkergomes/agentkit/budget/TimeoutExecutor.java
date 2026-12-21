package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Virtual-Thread-backed wall-clock timeout executor with optional deterministic fallback.
 */
public final class TimeoutExecutor implements AutoCloseable {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(45);

    private final Duration defaultTimeout;
    private final ExecutorService executor;

    public TimeoutExecutor() {
        this(DEFAULT_TIMEOUT);
    }

    public TimeoutExecutor(Duration defaultTimeout) {
        Objects.requireNonNull(defaultTimeout, "defaultTimeout must not be null");
        if (defaultTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "defaultTimeout must not be negative, got " + defaultTimeout);
        }
        this.defaultTimeout = defaultTimeout;
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public Duration defaultTimeout() {
        return defaultTimeout;
    }

    public <T> TimeoutResult<T> run(Callable<T> task) {
        return run(task, defaultTimeout, null);
    }

    public <T> TimeoutResult<T> run(Callable<T> task, Duration timeout) {
        return run(task, timeout, null);
    }

    public <T> TimeoutResult<T> run(Callable<T> task, Duration timeout, Supplier<T> fallback) {
        Objects.requireNonNull(task, "task must not be null");
        Duration eff = timeout != null ? timeout : defaultTimeout;
        if (eff.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative, got " + eff);
        }

        long startNanos = System.nanoTime();
        if (eff.isZero()) {
            T value = invokeUnchecked(task);
            return new TimeoutResult<>(value, false, false, elapsedMs(startNanos));
        }

        Future<T> future = executor.submit(task);
        try {
            T value = future.get(eff.toNanos(), TimeUnit.NANOSECONDS);
            return new TimeoutResult<>(value, false, false, elapsedMs(startNanos));
        } catch (TimeoutException e) {
            future.cancel(true);
            if (fallback != null) {
                T fbValue = fallback.get();
                return new TimeoutResult<>(fbValue, true, true, elapsedMs(startNanos));
            }
            return new TimeoutResult<>(null, true, false, elapsedMs(startNanos));
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for task completion", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new RuntimeException("Task failed with checked exception", cause);
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    private static <T> T invokeUnchecked(Callable<T> task) {
        try {
            return task.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Task failed with checked exception", e);
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
