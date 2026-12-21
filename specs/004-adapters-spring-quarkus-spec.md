# Spec 004 — Framework Adapters & Examples

## 1. Purpose
Define the thin, idiomatic adapters connecting `agentkit-core` to LangChain4j, Spring Boot `4.2.x` + Spring AI `2.1.x`, Quarkus `3.40.x` LTS, and offline zero-token examples.

## 2. `agentkit-langchain4j`
- BOM: `dev.langchain4j:langchain4j-bom:1.25.0`.
- Adapters:
  - `AgentKitInputGuardrail` implementing LangChain4j `InputGuardrail` (delegates to `InputGuard`; maps `Rejected` to guardrail failure without leaking raw secrets, replaces user message with `wrappedText` on `Allowed`).
  - `AgentKitBudgetChatModel` decorating `ChatModel` (runs `BudgetRouter` / `GuardedBudgetRouter` pre-flight check, maps errors to `ErrorKind`, records actual usage, handles `MODEL_NOT_FOUND` pacer rollback and actor reservation release on failure).
  - `LangChain4jRepairClient` implementing `RepairClient` over a `ChatModel`.

## 3. `agentkit-spring-ai` (Spring Boot `4.2.1` + Spring AI `2.1.1`)
- BOMs (module-local): `spring-boot-dependencies:4.2.1`, `spring-ai-bom:2.1.1`.
- Uses **Jackson 3** (`tools.jackson.databind.json.JsonMapper`) adapted directly as a `JsonCodec` bean when present (no Jackson 2 dependency required).
- Auto-configuration registered in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
- `@ConfigurationProperties(prefix = "agentkit")`:
  - `agentkit.safety.enabled` (default `true`): registers `GuardConfig`, `InputGuard`, `AgentKitSafetyCallAdvisor`.
  - `agentkit.budget.enabled` (default `false`): registers `BudgetRouter`, `CircuitBreaker`, `QuotaLedger` (defaults to `InMemoryQuotaLedger` if no user bean), `AgentKitBudgetCallAdvisor`.
  - `agentkit.structured.enabled` (default `true`): registers `JsonCodec` (Jackson 3 adapter) and helper factories.
- Advisors use Spring AI **`CallAdvisor`** API (`CallAdvisorChain`, `ChatClientRequest`, `ChatClientResponse`) — NOT legacy `CallAroundAdvisor`.
- Optional **Micrometer** (`MeterRegistry`) integration when on classpath (`agentkit.safety.redactions`, `agentkit.safety.rejections`, `agentkit.budget.decisions`, `agentkit.budget.tokens`).

## 4. `agentkit-quarkus` (Quarkus `3.40.2.1` LTS Extension)
- Two-module extension (Decision 2A):
  - `agentkit-quarkus/runtime` (`artifactId = agentkit-quarkus`)
  - `agentkit-quarkus/deployment` (`artifactId = agentkit-quarkus-deployment`)
- Module-local BOMs: `io.quarkus.platform:quarkus-bom:3.40.2.1`, `io.quarkus.platform:quarkus-langchain4j-bom:3.40.2.1`.
- `@ConfigMapping(prefix = "agentkit")` for `safety`, `budget`, and `structured` properties.
- CDI producers with `@DefaultBean` and `@IfBuildProperty` toggles per pillar.
- `@BuildStep` processor registering extension feature (`FeatureBuildItem("agentkit")`), additional CDI beans, and `ReflectiveClassBuildItem` metadata for GraalVM Native Image compatibility.
- Integrates directly with `agentkit-langchain4j` beans (`InputGuardrail`, `BudgetChatModel`).

## 5. `agentkit-examples` (3 Offline Zero-Token Apps)
1. **Standalone Java 21** (zero framework): wires `InputGuard` + `BudgetRouter`/`ActorQuotaGuard` + `JdbcQuotaLedger` (SQLite WAL / H2) + `StructuredPipeline` with a mocked provider.
2. **Spring Boot + Spring AI**: demonstrates `application.yml` toggles and `CallAdvisor` chain with a fake `ChatModel`.
3. **Quarkus + LangChain4j**: demonstrates `@ConfigMapping` + CDI injection of `InputGuard` and `AgentKitBudgetChatModel` offline.
