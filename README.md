# agentkit-java

Surgical **Java 21+ (LTS)** extension of [`agentkit`](https://github.com/willkergomes/agentkit) focused on the gaps in enterprise Java AI stacks (Spring Boot + Spring AI, Quarkus + LangChain4j, and standalone JVM apps):

1. **`safety`** — Zero-token input firewall, EN/PT-BR prompt-injection detection, closing-tag-escaped `<untrusted_input>` envelope, and checksum-validated LGPD/Brazil PII & secret redaction (CPF, CNPJ, Luhn card, email, phone, API tokens).
2. **`budget`** — Pre-flight FinOps token/cost estimation with EWMA/p50/p90 calibration, semantic error taxonomy (`ErrorKind`), persisted circuit breakers, quota groups, pacing with rollback, multi-tenant actor quotas (`ActorQuotaGuard`), and Virtual-Thread-safe timeouts.
3. **`structured`** — Robust JSON extraction (BOM, `<think>` blocks including unclosed EOF, fences, prose), compact `|` pipe-table serialization, immutable zero-token normalizers, `protectedKeys` merging, stateless targeted repair, and bounded multi-turn `ConversationalDraftEngine`.

We deliberately do **not** reimplement provider HTTP clients, batch runners, or media pipelines that Spring AI and LangChain4j already handle well.

## Modules

| Module | Artifact | Description |
| --- | --- | --- |
| `agentkit-bom` | `io.github.willkergomes.agentkit:agentkit-bom` | Bill of Materials (internal artifacts only, zero classpath pollution) |
| `agentkit-core` | `io.github.willkergomes.agentkit:agentkit-core` | Zero-dependency Java 21 core (`safety`, `budget`, `structured`, `spi`) + built-in `SimpleJsonCodec` + `InMemory*` stores |
| `agentkit-json-jackson` | `io.github.willkergomes.agentkit:agentkit-json-jackson` | Optional Jackson 2 implementation of `JsonCodec` discovered via `ServiceLoader` |
| `agentkit-store-jdbc` | `io.github.willkergomes.agentkit:agentkit-store-jdbc` | Pure JDBC ACID stores (`JdbcQuotaLedger`, `JdbcActorQuotaStore`) for PostgreSQL, SQLite WAL, and H2 |
| `agentkit-langchain4j` | `io.github.willkergomes.agentkit:agentkit-langchain4j` | Framework-agnostic LangChain4j adapters (`AgentKitInputGuardrail`, `AgentKitBudgetChatModel`, `LangChain4jRepairClient`) |
| `agentkit-spring-ai` | `io.github.willkergomes.agentkit:agentkit-spring-ai` | Spring Boot `4.2.x` + Spring AI `2.1.x` auto-configuration, `CallAdvisor` interceptors, Jackson 3 `JsonCodec`, optional Micrometer metrics |
| `agentkit-quarkus` | `io.github.willkergomes.agentkit:agentkit-quarkus` | Quarkus `3.40.x` LTS extension (`runtime` + `deployment`), `@ConfigMapping`, CDI producers, GraalVM Native Image metadata |
| `agentkit-examples` | `io.github.willkergomes.agentkit:agentkit-examples` | 3 offline zero-token examples: Standalone, Spring Boot + Spring AI, Quarkus + LangChain4j |

## Quick Start (3 Consumption Modes)

### 1. Standalone Java 21 (Zero Framework)

```java
InputGuard guard = new InputGuard(GuardConfig.defaults());
GuardResult inspected = guard.inspect(userText);

JdbcQuotaLedger ledger = new JdbcQuotaLedger(dataSource, Clock.systemUTC(), HeaderMode.CONSERVATIVE);
JdbcActorQuotaStore actorStore = new JdbcActorQuotaStore(dataSource, Clock.systemUTC());
BudgetRouter router = new BudgetRouter(List.of(profile), ledger);
GuardedBudgetRouter guarded = new GuardedBudgetRouter(router, new ActorQuotaGuard(actorStore, planRegistry, Clock.systemUTC()));

StructuredPipeline pipeline = StructuredPipeline.builder()
        .codec(JsonCodecs.defaultCodec()) // Jackson 2 via ServiceLoader, or SimpleJsonCodec fallback
        .addNormalizer(Normalizers.stripStrings())
        .verifier(verifier)
        .repairClient(repairClient)
        .build();
```

Runnable offline demo (H2 + SQLite WAL): [`agentkit-examples/example-standalone`](agentkit-examples/example-standalone/src/main/java/io/github/willkergomes/agentkit/examples/standalone/StandaloneExampleApp.java).

### 2. Spring Boot `4.2.1` + Spring AI `2.1.1`

Add `agentkit-spring-ai` and configure `application.yml`:

```yaml
agentkit:
  safety:
    enabled: true
    max-chars: 2000
  budget:
    enabled: true
    header-mode: CONSERVATIVE
  structured:
    enabled: true
    repair-max-attempts: 2
```

`AgentKitAutoConfiguration` registers `InputGuard`, `AgentKitSafetyCallAdvisor`, `AgentKitBudgetCallAdvisor`, Jackson 3 `JsonCodec` (when `tools.jackson.databind.json.JsonMapper` is present), and optional Micrometer `AgentKitMetrics` (when `MeterRegistry` is present).

Runnable offline demo: [`agentkit-examples/example-spring-ai`](agentkit-examples/example-spring-ai/src/main/java/io/github/willkergomes/agentkit/examples/springai/SpringAiExampleApp.java).

### 3. Quarkus `3.40.2.1` LTS + LangChain4j

Add `agentkit-quarkus` (plus `agentkit-langchain4j` for `AgentKitBudgetChatModel` / `LangChain4jRepairClient`) and configure `application.properties`:

```properties
agentkit.safety.enabled=true
agentkit.safety.max-chars=2000
agentkit.budget.enabled=true
agentkit.budget.header-mode=CONSERVATIVE
agentkit.structured.enabled=true
agentkit.structured.repair-max-attempts=2
```

Inject `AgentKitInputGuardrail`, `QuotaLedger`, `CircuitBreaker`, `RouterConfig`, `JsonCodec`, and `RepairConfig` directly via CDI (`@DefaultBean`, toggleable via `@IfBuildProperty`). GraalVM Native Image reflection metadata is registered at build time by `AgentKitProcessor`.

Runnable offline demo: [`agentkit-examples/example-quarkus`](agentkit-examples/example-quarkus/src/main/java/io/github/willkergomes/agentkit/examples/quarkus/QuarkusExampleApp.java).

## Build & Verify

Requires **JDK 21+**. Maven is provisioned automatically via the Maven Wrapper (`3.3.4` / Maven `3.9.16`).

```bash
# Linux / macOS
./mvnw -B verify

# Windows PowerShell
.\mvnw.cmd -B verify
```

## Governance & Specifications

- Engineering rules: [`AGENTS.md`](AGENTS.md)
- Live wave tracker (SSoT): [`docs/SYNC_CONTEXT.md`](docs/SYNC_CONTEXT.md)
- Architecture decisions: [`docs/ARCHITECTURE_DECISIONS.md`](docs/ARCHITECTURE_DECISIONS.md)
- Executable specs: [`specs/`](specs/)

## Licensing & Attribution

The software in this repository is licensed under [Apache License 2.0](LICENSE).
The specification documents in [`specs/`](specs/) and archived prompts in
[`.agents/prompts/`](.agents/prompts/) are separately licensed under
[Creative Commons Attribution 4.0 International (CC BY 4.0)](LICENSE-CC-BY-4.0);
see the `LICENSE` files in those directories for scope details.

Project attribution is recorded in [`NOTICE`](NOTICE). If you use or cite this
project, citation information is available in [`CITATION.cff`](CITATION.cff).
