# Wave 2A Executor Prompt — `agentkit-core:budget`

Execute Wave 2A (`agentkit-core:budget`) in `D:\Projects\api\agentkit-java` strictly following `specs/002-budget-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-02a-budget-core.md` — save the full 3-block Wave 2A Executor Prompt cleanly in Markdown for versioned history and remote reuse.
2. Production classes in `agentkit-core/src/main/java/io/github/willkergomes/agentkit/budget/`:
   - Enums: `Tier`, `ThinkingLevel`, `DailyWindowMode`, `RateLimitPolicy`, `HeaderMode`, `MediaKind`, `Modality`, `ErrorKind`, `RoutingAction`, `CircuitState`.
   - Models & Exceptions (Java 21 immutable `record`s with compact-constructor validation and builders where ergonomic):
     - `AccountProfile` (with fluent `Builder`, `safetyMargin` in `(0.0, 1.0]`, `contextWindow > 0`, `maxOutputTokens > 0`, `quotaResetTz` (`ZoneId`, default `ZoneOffset.UTC`), `dailyWindowMode`, `modalityPriorities`, `quotaGroupId`, `enabled`, `priorityFor(Modality)`, `effectiveThinkingCostPer1m()`)
     - `MediaItem` (`kind`, `mimeType`, `width`, `height`, `durationSec`, `fps`, `sizeBytes`, `dataBytes`, `inlineB64`, `toBase64()`, `encodedSizeBytes()`)
     - `CallSpec` (with fluent `Builder`, `taskType`, `systemText`, `promptText`, `mediaItems`, `cachePrefixChars`, `expectedOutputTokens`, `thinkingLevel`, `requiresVision`, `requiresVideo`, `maxCostUsd`, `allowBatchDefer`, `allowDowngrade`, `metadata`, `modality()`)
     - `TokenEstimate` (MUST preserve `rawInputTokens` and `rawCachedInputTokens` alongside calibrated `inputTokens`/`cachedInputTokens`, plus `totalInputTokens()`, `rawTotalInputTokens()`, `worstCaseTotalTokens()`)
     - `RateLimitSnapshot`, `ActualUsage` (`totalTokens()`), `ProviderError`, `ProviderCallException` (`extends RuntimeException`), `CalibrationStats`, `UsageSnapshot`, `BreakerStatus`, `RoutingDecision` (with `RejectedProfile(String profileId, String reason)` or `List<RejectedProfile>`), `ActorUsageSnapshot`, `ActorQuotaPolicy` (with `Builder`), `ActorQuotaDecision`, `GuardedRoutingDecision`, `TimeoutResult<T>`, `CostCalculator` (`computeCostUsd(...)`).
   - SPI Interfaces:
     - `TokenEstimator` (`estimate(CallSpec, AccountProfile, CalibrationStats)`)
     - `QuotaLedger` (`headerMode()`, `getUsage(AccountProfile, Instant)`, `reserve(AccountProfile, TokenEstimate, Duration, Instant)`, `releaseReservation(String)`, `recordCall(AccountProfile, CallSpec, TokenEstimate, ActualUsage, RateLimitSnapshot, String)`, `getCalibration(String, String, String, ThinkingLevel)`, `reconcileHeaders(AccountProfile, RateLimitSnapshot, Instant)`, `getBreaker(String)`, `saveBreaker(BreakerStatus)`, `prune(Duration, Instant)`)
     - `ActorQuotaStore` (`getUsage(String, String, Instant, Instant)`, `reserve(String, String, Modality, int, double, Duration, Instant)`, `releaseReservation(String)`, `recordUsage(String, String, Modality, int, double, String, Instant)`, `prune(Duration, Instant)`)
   - Core Engines & In-Memory Stores:
     - `QuotaWindows.java` (`dayStartUtc(AccountProfile, Instant)`, `dayStartUtc(ZoneId, Instant)`, `nextDailyResetUtc(AccountProfile, Instant)`, `monthStartUtc(AccountProfile, Instant)`)
     - `DefaultTokenEstimator.java` (text char heuristic default `4.0`, `defaultOutputP50 = 512`, `outputP90Multiplier = 1.6`, `minCalibrationSamples = 5`, `ratioClamp = [0.5, 4.0]`, thinking budgets `NONE=0, LOW=256, MEDIUM=1024, HIGH=4096`, media estimates for image/video/audio/document, cache prefix split, clamping output to `profile.maxOutputTokens`)
     - `InMemoryQuotaLedger.java` (`ReentrantLock` + `Clock`, configurable `HeaderMode`, TTL reservations anti-TOCTOU, shared `quotaGroupId` usage aggregation when `profile.quotaGroupId() != null`, EWMA `alpha = 0.2` + sorted-window p50/p90 calibration using `estimate.rawTotalInputTokens()` and IGNORING `actualInput == 0`, header reconciliation, breaker persistence, `prune`)
     - `InMemoryActorQuotaStore.java` (`ReentrantLock`, 60s sliding window + daily + `scopeId` multimodal count + TTL reservations + `prune`)
     - `CircuitBreakerConfig.java` & `CircuitBreaker.java` (`Clock`, persisted via `QuotaLedger`, auto `OPEN -> HALF_OPEN` when `now >= openedUntilUtc`, all 8 `ErrorKind` rules)
     - `QuotaPacer.java` (`ReentrantLock`, `minInterval`, `waitSeconds(Instant)`, `markDispatched(Instant)`, 1-step `rollback()`)
     - `RouterConfig.java` & `BudgetRouter.java` (`ReentrantLock` + `Clock`, modality priority sorting, `RateLimitPolicy` (`SAME_TIER_FALLBACK_THEN_WAIT`, `WAIT`, `FALLBACK`), `HeaderMode` (`CONSERVATIVE`, `AUTHORITATIVE`, `IGNORE`), thinking downgrade `HIGH -> MEDIUM -> LOW -> NONE`, TTL reservation on allow/fallback/downgrade, `MODEL_NOT_FOUND` pacer rollback, `FATAL_SPEND_CAP` propagation to same `(provider, accountId)` or same `quotaGroupId`, `FATAL_QUOTA_DAILY` propagation to same `quotaGroupId` when `propagateGroupDailyQuota = true`)
     - `PlanRegistry.java`, `ActorQuotaGuard.java` (`ReentrantLock` + `Clock`), `GuardedBudgetRouter.java`
     - `TimeoutExecutor.java` (Java 21 Virtual Threads via `Executors.newVirtualThreadPerTaskExecutor()`, hard wall-clock timeout, optional deterministic fallback, `AutoCloseable`)
3. Offline zero-token JUnit 5 tests in `agentkit-core/src/test/java/io/github/willkergomes/agentkit/budget/`:
   - `TokenEstimatorAndCalibrationTest.java`
   - `CircuitBreakerTest.java`
   - `BudgetRouterTest.java` (including Virtual-Thread concurrent reservation anti-TOCTOU test, `quotaGroupId`, modality priority, thinking downgrade, `MODEL_NOT_FOUND` pacer rollback, `WAIT`/`FALLBACK`/`DEFER_BATCH`/`DENY`)
   - `ActorQuotaAndGuardedRouterTest.java` (`unlimited=true`, RPM/text RPD/multimodal RPD/scope/tokens/budget denials, `DENY_ACTOR_QUOTA` never mutating provider breaker, actor reservation released when router denies or provider errors)
   - `TimeoutExecutorTest.java` (success, timeout without fallback, timeout with fallback, zero-timeout bypass)

### Files to Update
- `docs/SYNC_CONTEXT.md` — split Wave 2 into Wave 2A (checked `[x]`) and Wave 2B (`agentkit-store-jdbc`, pending `[ ]`), and set Current Wave = Wave 2A (completed) and Next Wave = Wave 2B (`agentkit-store-jdbc`).

### Explicitly Out of Scope
- Do NOT touch `safety`, `structured`, `agentkit-store-jdbc` (Wave 2B), `agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`, or `agentkit-examples`.
- Do NOT add any compile/runtime dependency to `agentkit-core`.
- Keep EVERY `.java` file in `agentkit-core` strictly `<= 500` lines (enforced by `ArchitectureHealthTest`).
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases
Read `specs/002-budget-spec.md` in full before coding. Key non-negotiable invariants:
1. **Anti-drift EWMA**: compute `ratio = actualTotalInput / estimate.rawTotalInputTokens()` (NEVER divide by calibrated `inputTokens`); skip EWMA update when `actualTotalInput <= 0` or `rawTotalInputTokens <= 0`.
2. **CircuitBreaker**:
   - `INVALID_REQUEST` MUST NEVER increment `failureCount` or open the breaker.
   - `FATAL_QUOTA_DAILY` opens immediately until `error.resetAtUtc()` or `QuotaWindows.nextDailyResetUtc(profile, now)`.
   - `FATAL_SPEND_CAP` opens immediately until `max(now + spendCapCooldown, error.resetAtUtc)` (default 24h).
   - `AUTH_ERROR` (6h) and `MODEL_NOT_FOUND` (24h) open immediately.
   - `TRANSIENT_RATE_LIMIT` opens on `HALF_OPEN` failure or `failures >= transientFailureThreshold` (default 3) using `min(retryAfterSec or baseCooldown, maxCooldown)`.
   - `PROVIDER_5XX` / `NETWORK` opens on `HALF_OPEN` failure or `failures >= failureThreshold` (default 3) with exponential cooldown `min(base * 2^(failures - threshold), maxCooldown)`.
3. **GuardedBudgetRouter**:
   - `DENY_ACTOR_QUOTA` MUST NEVER touch `BudgetRouter` or `CircuitBreaker`.
   - If `BudgetRouter.planCall` returns anything other than `ALLOW`/`FALLBACK`/`DOWNGRADE`, release actor reservation immediately.
   - On `recordError`, release actor reservation immediately before delegating to `BudgetRouter.recordError`.
4. **Virtual-Thread Safety**: use `ReentrantLock` everywhere (no `synchronized`), and injectable `java.time.Clock` everywhere.

## Block 3 — Verification Gate
1. Verify clean `git status -sb` before editing.
2. Run in PowerShell 5.1 (without `&&` or `||`):
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
   $env:Path = "$env:JAVA_HOME\bin;$env:Path"
   Set-Location "D:\Projects\api\agentkit-java"
   .\mvnw.cmd -B verify
   ```
   (If Spotless flags formatting, run `.\mvnw.cmd -B spotless:apply` and re-run `.\mvnw.cmd -B verify`.)
3. Confirm ALL tests pass (`ArchitectureHealthTest` including 500-line ceiling & module isolation, all `safety` tests, all new `budget` tests), JaCoCo `check >= 85%` (`LINE`) passes on `agentkit-core`, Enforcer passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and create exactly 1 atomic English Conventional Commit:
   `feat(budget): implement FinOps estimator, circuit breaker, router, actor quotas, and timeout executor`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
