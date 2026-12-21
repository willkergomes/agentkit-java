# Wave 5 Executor Prompt — v0.1.1 Hardening, Bugfixes & Governance

Execute Wave 5 (`v0.1.1` Hardening, Bugfixes & Governance) in `D:\Projects\api\agentkit-java` following `AGENTS.md` and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-05-hardening.md` — save the full 3-block Wave 5 Executor Prompt cleanly in Markdown.
2. Canonical error classifier in `agentkit-core`:
   - `agentkit-core/src/main/java/io/github/willkergomes/agentkit/budget/ProviderErrorClassifier.java` (zero-dep canonical classifier mapping optional HTTP status code + error message + optional `Throwable` cause into canonical `ProviderError` across all 8 `ErrorKind`s, explicitly separating `FATAL_SPEND_CAP`, `FATAL_QUOTA_DAILY`, and `TRANSIENT_RATE_LIMIT` even on HTTP 429, and avoiding false positives like `"author"` for `AUTH_ERROR`).
   - `agentkit-core/src/test/java/io/github/willkergomes/agentkit/budget/ProviderErrorClassifierTest.java` (covering all 8 `ErrorKind`s, 429 disambiguation for spend cap / daily quota / transient RPM/TPM, `"author"` non-match, `IOException` cause chain).
3. Calibration helper extracted from `JdbcQuotaLedger`:
   - `agentkit-store-jdbc/src/main/java/io/github/willkergomes/agentkit/store/jdbc/JdbcCalibrationSupport.java` (extract calibration query/EWMA/percentile logic from `JdbcQuotaLedger` so `JdbcQuotaLedger.java` drops cleanly under 500 lines).

### Files to Update
- `agentkit-core/src/main/java/io/github/willkergomes/agentkit/structured/JsonCodecs.java` — cache the default `JsonCodec` in a lazy initialization holder (`DefaultHolder.INSTANCE`) so `defaultCodec()` does NOT re-run `ServiceLoader.load()` and instantiate a new `ObjectMapper` on every call; keep `defaultCodec(ClassLoader)` dynamic for custom classloaders; add unit test verifying `assertSame(JsonCodecs.defaultCodec(), JsonCodecs.defaultCodec())`.
- `agentkit-core/src/main/java/io/github/willkergomes/agentkit/structured/DefaultPayloadMerger.java` — remove unnecessary `@SuppressWarnings("unchecked")` on line 48; keep existing `public boolean deep()` intact for `v0.1.0` SemVer compatibility and add symmetric static factory methods `ofShallow()` (`new DefaultPayloadMerger(false)`) and `ofDeep()` (`new DefaultPayloadMerger(true)`).
- `agentkit-core/src/test/java/io/github/willkergomes/agentkit/budget/BudgetRouterTest.java` — assert `batchDec` (e.g. `assertEquals(RoutingAction.FALLBACK, batchDec.action())` and `assertNotNull(batchDec.reservationId())`) to eliminate the unused local variable warning and assert the commented behavior.
- `agentkit-store-jdbc/src/main/java/io/github/willkergomes/agentkit/store/jdbc/JdbcQuotaLedger.java` — acquire `ReentrantLock` ONLY when `dialect == JdbcDialect.SQLITE` (never serialize PostgreSQL/H2 threads on a JVM lock!); delegate calibration persistence/calculation to `JdbcCalibrationSupport` so `JdbcQuotaLedger.java` stays `< 500` lines.
- `agentkit-store-jdbc/src/main/java/io/github/willkergomes/agentkit/store/jdbc/JdbcActorQuotaStore.java` — acquire `ReentrantLock` ONLY when `dialect == JdbcDialect.SQLITE`.
- `agentkit-store-jdbc/src/test/java/io/github/willkergomes/agentkit/store/jdbc/JdbcActorQuotaStoreTest.java` — assert `assertNotNull(r2)` to eliminate the unused local variable warning.
- `agentkit-langchain4j/src/main/java/io/github/willkergomes/agentkit/langchain4j/AgentKitBudgetChatModel.java` — delegate error classification (including `RateLimitException` / HTTP 429 message disambiguation for `FATAL_SPEND_CAP` and `FATAL_QUOTA_DAILY`) to `ProviderErrorClassifier`, and add tests in `LangChain4jAdaptersTest.java` covering `FATAL_QUOTA_DAILY` and `FATAL_SPEND_CAP` on `RateLimitException`.
- `agentkit-spring-ai/src/main/java/io/github/willkergomes/agentkit/springai/AgentKitBudgetCallAdvisor.java` — delegate `classifyError` to `ProviderErrorClassifier` (eliminating `"author"` false positive and adding `FATAL_QUOTA_DAILY` support), and add tests in `AgentKitSpringAiAutoConfigurationTest.java`.
- `.github/workflows/ci.yml` — add top-level `permissions: { contents: read }`.
- `pom.xml` — configure `<compilerArgs><arg>-Xlint:all,-processing,-serial</arg></compilerArgs>` in `maven-compiler-plugin` pluginManagement (fix any real `-Xlint` warnings revealed across the 14 modules so compilation is 100% warning-free!).
- `.agents/EXECUTOR.md`, `.agents/ORCHESTRATOR_ARCHITECT.md`, and `docs/SYNC_CONTEXT.md` — add the 3 governance improvements (zero compiler `-Xlint` warnings, full `ErrorKind` enum coverage in adapter classifiers, no uncached `ServiceLoader` in hot paths & no JVM locks on concurrent SQL dialects) and record Wave 5 in `docs/SYNC_CONTEXT.md`.

### Explicitly Out of Scope
- Do NOT bump Maven versions (stay on `0.1.0` for now) and do NOT run `git push`.
- Do NOT add any compile/runtime dependency to `agentkit-core`.

## Block 2 — Exact Contracts & Edge Cases
1. `ProviderErrorClassifier`:
   - `classify(Integer statusCode, String message, Throwable cause)` and convenience `classify(Throwable error)`:
   - Check `IOException` in cause chain -> `NETWORK`.
   - Spend cap patterns (even on 429 or 402): `statusCode == 402`, or lowercase message matching `spend cap`, `spending cap`, `billing hard limit`, `monthly budget`, `insufficient_quota` (with billing/budget/exceeded your current quota) -> `FATAL_SPEND_CAP`.
   - Daily quota patterns (even on 429): lowercase message matching `daily quota`, `requests per day`, `tokens per day`, `generaterequestsperday`, `perday`, `\brpd\b`, `\btpd\b` -> `FATAL_QUOTA_DAILY`.
   - Remaining 429 or `rate limit` / `ratelimit` / `too many requests` -> `TRANSIENT_RATE_LIMIT`.
   - `401` / `403` or `unauthorized` / `forbidden` / `invalid api key` / `authentication` (word-bounded, NEVER substring `"auth"` matching `"author"`) -> `AUTH_ERROR`.
   - `404` or `model not found` / `modelnotfound` -> `MODEL_NOT_FOUND`.
   - `400`..`499` (other than 401/402/403/404/429) or `invalid request` / `invalidrequest` / `bad request` -> `INVALID_REQUEST`.
   - `timeout` / `timed out` -> `NETWORK`.
   - Otherwise `PROVIDER_5XX`.
2. `JsonCodecs.defaultCodec()`: thread-safe lazy holder returning the cached instance (`assertSame`).
3. `JdbcQuotaLedger` & `JdbcActorQuotaStore`: helper `withDialectLock(Supplier<T>)` that only locks `ReentrantLock` when `dialect == JdbcDialect.SQLITE`.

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
3. Confirm ALL 14/14 reactor modules succeed (`BUILD SUCCESS`), ZERO compiler warnings under `-Xlint:all,-processing,-serial`, ALL tests pass, ArchUnit passes, Enforcer passes, JaCoCo `>= 85%` passes on `core`/`store-jdbc`/`json-jackson`, and Spotless passes.
4. Create exactly 1 atomic English Conventional Commit:
   `fix(hardening): cache default JsonCodec, add canonical ProviderErrorClassifier, scope JDBC lock to SQLite, and enable -Xlint`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
