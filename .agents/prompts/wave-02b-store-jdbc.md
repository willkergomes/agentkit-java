# Wave 2B Executor Prompt — `agentkit-store-jdbc`

Execute Wave 2B (`agentkit-store-jdbc`) in `D:\Projects\api\agentkit-java` strictly following `specs/002-budget-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-02b-store-jdbc.md` — save the full 3-block Wave 2B Executor Prompt cleanly in Markdown.
2. Production classes in `agentkit-store-jdbc/src/main/java/io/github/willkergomes/agentkit/store/jdbc/`:
   - `JdbcStoreException.java` (`extends RuntimeException` wrapping `SQLException` with context)
   - `JdbcDialect.java` (`enum`: `POSTGRESQL`, `SQLITE`, `H2`; auto-detection from `DataSource`/`DatabaseMetaData` product name & URL; DDL table/index definitions for all 7 tables)
   - `JdbcSchemaInitializer.java` (idempotent `CREATE TABLE IF NOT EXISTS` & `CREATE INDEX IF NOT EXISTS` for `call_events`, `reservations`, `calibration_stats`, `circuit_breakers`, `header_snapshots`, `actor_usage_events`, `actor_reservations`; for `SQLITE` executes `PRAGMA journal_mode=WAL`, `PRAGMA synchronous=NORMAL`, `PRAGMA busy_timeout=5000`)
   - `JdbcQuotaLedger.java` (implements `QuotaLedger` over `javax.sql.DataSource`, pure JDK `java.sql` zero ORM, ACID transactions `setAutoCommit(false)`/`commit()`/`rollback()`, `ReentrantLock` for SQLite single-writer safety + Virtual-Thread safety, configurable `HeaderMode`, shared `quotaGroupId` usage queries, EWMA `alpha=0.2` + sorted-window p50/p90 calibration strictly on `estimate.rawTotalInputTokens()` ignoring `actualInput <= 0`, `reconcileHeaders`, `getBreaker`/`saveBreaker`, `prune`)
   - `JdbcActorQuotaStore.java` (implements `ActorQuotaStore` over `javax.sql.DataSource`, pure JDBC ACID transactions, `ReentrantLock` for SQLite safety, 60s sliding window + daily + `scopeId` multimodal counts, TTL reservations, atomic `recordUsage` releasing reservation + inserting event, `prune`)
3. Offline JUnit 5 tests in `agentkit-store-jdbc/src/test/java/io/github/willkergomes/agentkit/store/jdbc/`:
   - `JdbcDialectTest.java` (detection + DDL generation checks for `POSTGRESQL`, `SQLITE`, `H2`)
   - `JdbcQuotaLedgerTest.java` (parametrized across **H2** and **SQLite WAL** file in `@TempDir`: TTL reservations + anti-TOCTOU, `quotaGroupId`, EWMA/p50/p90 anti-drift, `actualInput == 0` ignored, header reconciliation, circuit breaker persisted across distinct `JdbcQuotaLedger` instances, `prune`, end-to-end with `BudgetRouter`)
   - `JdbcActorQuotaStoreTest.java` (parametrized across **H2** and **SQLite WAL** file in `@TempDir`: RPM, text/multimodal RPD, `scopeId` isolation, atomic `recordUsage` + `releaseReservation`, `prune`, end-to-end with `GuardedBudgetRouter`)

### Files to Update
- `agentkit-store-jdbc/pom.xml` — add JaCoCo `check` execution bound to `verify` enforcing `>= 0.85` `LINE` coverage ratio at `BUNDLE` level.
- `docs/SYNC_CONTEXT.md` — mark Wave 2B complete (`[x]`) and set Current Wave = Wave 2B (completed) and Next Wave = Wave 3 (`agentkit-core:structured` + `agentkit-json-jackson`).

### Explicitly Out of Scope
- Do NOT modify `agentkit-core`, `agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`, or `agentkit-examples`.
- Do NOT add any compile-scope dependencies to `agentkit-store-jdbc` beyond `agentkit-core` (`sqlite-jdbc` and `h2` remain `test` scope only).
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases
Read `agentkit-core/src/main/java/io/github/willkergomes/agentkit/budget/QuotaLedger.java`, `ActorQuotaStore.java`, and `InMemoryQuotaLedger.java` so `JdbcQuotaLedger` and `JdbcActorQuotaStore` have 100% behavioral parity:
1. **Timestamps**: store UTC epoch milliseconds (`BIGINT`) deterministically.
2. **Portable ACID Upserts**: use `DELETE` + `INSERT` inside the same ACID transaction (or dialect-specific upsert) for `calibration_stats`, `circuit_breakers`, and `header_snapshots` so SQLite, H2, and PostgreSQL all work identically without dialect quirks.
3. **SQLite WAL & Virtual Threads**: apply `PRAGMA busy_timeout=5000` on SQLite connections and guard write transactions with `ReentrantLock` (never `synchronized`) so concurrent Virtual-Thread tests never hit `SQLITE_BUSY`.
4. **Calibration Window**: maintain EWMA (`alpha = 0.2`) and sorted-window p50/p90 (last 200 samples from `call_events` for `(provider, model, task_type, thinking_level)`) matching `InMemoryQuotaLedger` behavior; skip EWMA input ratio update when `actualTotalInput <= 0` or `rawTotalInputTokens <= 0`.
5. **Resource Hygiene**: always use `try-with-resources` for `Connection`, `PreparedStatement`, `ResultSet`, and rollback cleanly on failure.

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
3. Confirm ALL tests pass (`agentkit-core` + `agentkit-store-jdbc` on H2 and SQLite WAL), JaCoCo `check >= 85%` (`LINE`) passes on BOTH `agentkit-core` and `agentkit-store-jdbc`, Enforcer passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and create exactly 1 atomic English Conventional Commit:
   `feat(store-jdbc): implement pure JDBC QuotaLedger and ActorQuotaStore for PostgreSQL, SQLite WAL, and H2`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
