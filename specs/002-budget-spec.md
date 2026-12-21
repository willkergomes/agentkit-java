# Spec 002 — `agentkit-core:budget` & `agentkit-store-jdbc` (FinOps, Multi-Tenant Quotas & Resilience)

## 1. Reference Parity
Migrated from `D:\Projects\api\agentkit\src\agentkit\budget\` (`models.py`, `protocols.py`, `estimator.py`, `ledger.py`, `circuit_breaker.py`, `router.py`, `_pacer.py`, `timeout_executor.py`, `actor_quota.py`, `actor_store.py`).

## 2. Packages
- Core: `io.github.willkergomes.agentkit.budget` (zero imports from `safety`, `structured`, `java.sql`, or third-party libraries).
- JDBC: `io.github.willkergomes.agentkit.store.jdbc` (depends only on `agentkit-core` + JDK `java.sql`).

## 3. Enums & Models (`budget`)
- `Tier`: `FREE`, `PAID`
- `ThinkingLevel`: `NONE`, `LOW`, `MEDIUM`, `HIGH`
- `DailyWindowMode`: `ROLLING_24H`, `CALENDAR_DAY`
- `RateLimitPolicy`: `SAME_TIER_FALLBACK_THEN_WAIT`, `WAIT`, `FALLBACK`
- `HeaderMode`: `CONSERVATIVE`, `AUTHORITATIVE`, `IGNORE`
- `MediaKind`: `IMAGE`, `VIDEO`, `AUDIO`, `DOCUMENT`
- `Modality`: `TEXT`, `MULTIMODAL`
- `ErrorKind`: `TRANSIENT_RATE_LIMIT`, `FATAL_QUOTA_DAILY`, `FATAL_SPEND_CAP`, `AUTH_ERROR`, `MODEL_NOT_FOUND`, `INVALID_REQUEST`, `PROVIDER_5XX`, `NETWORK`
- `RoutingAction`: `ALLOW`, `WAIT`, `FALLBACK`, `DOWNGRADE`, `DEFER_BATCH`, `DENY`, `DENY_ACTOR_QUOTA`
- `CircuitState`: `CLOSED`, `OPEN`, `HALF_OPEN`
- Immutable `record`s: `AccountProfile` (`safetyMargin` in `(0, 1]`, `quotaResetTz` `ZoneId`, `dailyWindowMode`, `modalityPriorities`, `quotaGroupId`), `MediaItem`, `CallSpec`, `TokenEstimate` (MUST preserve `rawInputTokens` and `rawCachedInputTokens` separately from calibrated values), `RateLimitSnapshot`, `ActualUsage`, `ProviderError`, `CalibrationStats`, `UsageSnapshot`, `BreakerStatus`, `RoutingDecision`, `ActorUsageSnapshot`, `ActorQuotaPolicy`, `ActorQuotaDecision`, `GuardedRoutingDecision`, `TimeoutResult<T>`.
- `ProviderCallException extends RuntimeException` carrying `ProviderError`.

## 4. Token Estimation & EWMA Calibration (`DefaultTokenEstimator`)
- Default heuristic: `ceil(chars / charsPerToken)` (default `4.0`), `defaultOutputP50 = 512`, `outputP90Multiplier = 1.6`, `minCalibrationSamples = 5`, `ratioClamp = [0.5, 4.0]`.
- Thinking budgets: `NONE=0`, `LOW=256`, `MEDIUM=1024`, `HIGH=4096`.
- Media estimates: image (`258` base, tiled by `ceil(w/768) * ceil(h/768)` when `> 384x384`), video (`duration * fps * 290`), audio (`duration * 32`), document (`max(512, ceil(sizeBytes/16))`).
- **Anti-drift invariant**: always store and compute calibration ratio against `rawTotalInputTokens` (before applying previous EWMA multiplier), and **ignore** observations where `actualInput == 0`.
- Clamp `outputP50` and `outputP90` to `profile.maxOutputTokens`.

## 5. Circuit Breaker (`CircuitBreaker`)
- Persisted via `QuotaLedger.getBreaker` / `saveBreaker`.
- Auto-transitions expired `OPEN -> HALF_OPEN` when `clock.instant() >= openedUntilUtc`.
- Behavior by `ErrorKind`:
  - `INVALID_REQUEST`: **MUST NOT** increment `failureCount` or open breaker.
  - `FATAL_QUOTA_DAILY`: open immediately until `error.resetAtUtc` or next daily reset in `profile.quotaResetTz`.
  - `FATAL_SPEND_CAP`: open immediately (default `24h`, or `max(24h, error.resetAtUtc)`).
  - `AUTH_ERROR`: open immediately (default `6h`).
  - `MODEL_NOT_FOUND`: open immediately (default `24h`).
  - `TRANSIENT_RATE_LIMIT`: keep `CLOSED` until `transientFailureThreshold` (default `3`) or `HALF_OPEN` failure, then open respecting `retryAfterSec` capped by `maxCooldownSec`.
  - `PROVIDER_5XX` / `NETWORK`: open after `failureThreshold` (default `3`) with exponential cooldown `min(base * 2^exp, maxCooldownSec)`.

## 6. Quota Pacer & Routing (`QuotaPacer`, `BudgetRouter`)
- `QuotaPacer`: enforces `minInterval` between consecutive dispatches using `ReentrantLock` + injectable `Clock`, supporting **1-step rollback** when a call fails with `MODEL_NOT_FOUND`.
- `BudgetRouter`:
  - Sorts enabled profiles by `profile.priorityFor(modality)` ascending.
  - Supports `quotaGroupId` (shared RPM/RPD/daily budget aggregation and fatal spend-cap/daily-quota propagation across sibling profiles).
  - Respects `safetyMargin` (default `0.85`), `RateLimitPolicy`, `maxWait`, `HeaderMode` (`CONSERVATIVE` / `AUTHORITATIVE` / `IGNORE`), `enableThinkingDowngrade`, and TTL reservations (`reserveOnAllow`) anti-TOCTOU.
  - Uses `ReentrantLock` (Virtual-Thread safe).

## 7. Multi-Tenant Actor Quotas (`ActorQuotaGuard`, `PlanRegistry`, `GuardedBudgetRouter`)
- Enforces per `(actorId, planId, scopeId)`: `requestsPerMinute`, `textRequestsPerDay`, `multimodalRequestsPerDay`, `multimodalRequestsPerScope`, `estimatedTokensPerDay`, `dailyBudgetUsd`.
- `unlimited = true` bypasses all actor quota limits (for Admin/Staff).
- On denial: returns `RoutingAction.DENY_ACTOR_QUOTA` with `retryAfter` and **NEVER** mutates provider `CircuitBreaker` state.
- On provider failure after actor reservation: releases the actor reservation cleanly.

## 8. Non-Blocking Timeout (`TimeoutExecutor`)
- Java 21 Virtual-Thread-friendly execution (`Executors.newVirtualThreadPerTaskExecutor()` or bounded executor with clean cancellation).
- Returns `TimeoutResult<T>(value, timedOut, usedFallback, elapsedMs)` invoking optional fallback deterministically on timeout.

## 9. Persistence Ports & Implementations
- Ports: `QuotaLedger`, `ActorQuotaStore`, `TokenEstimator`.
- `agentkit-core`: thread-safe `InMemoryQuotaLedger` and `InMemoryActorQuotaStore` using `ReentrantLock` + `Clock`.
- `agentkit-store-jdbc`: `JdbcQuotaLedger` and `JdbcActorQuotaStore` over `javax.sql.DataSource` with pure JDBC ACID transactions and explicit DDL dialects for **PostgreSQL**, **SQLite WAL** (`PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL; PRAGMA busy_timeout=5000`), and **H2**.
- Tables: `call_events`, `reservations`, `calibration_stats`, `circuit_breakers`, `header_snapshots`, `actor_usage_events`, `actor_reservations`.

## 10. Test Matrix (Wave 2, JaCoCo >= 85%)
- Token estimation (text, cache prefix, image/video/audio/doc, EWMA anti-drift, `actualInput == 0` ignored).
- Every `ErrorKind` breaker transition + `HALF_OPEN` probe + `INVALID_REQUEST` never opens.
- `QuotaPacer` wait & rollback on `MODEL_NOT_FOUND`.
- `BudgetRouter` modality priority, `quotaGroupId` shared limits & fatal propagation, downgrade, `WAIT`/`FALLBACK`/`DEFER_BATCH`/`DENY`, TTL reservation concurrency under Virtual Threads.
- `ActorQuotaGuard` / `GuardedBudgetRouter`: plan limits, `unlimited`, `DENY_ACTOR_QUOTA` never mutates breaker, actor reservation released on provider error.
- `TimeoutExecutor`: success, timeout without fallback, timeout with fallback.
- `JdbcQuotaLedger` & `JdbcActorQuotaStore` tested against **H2** and **SQLite WAL** (plus DDL validation for PostgreSQL).
