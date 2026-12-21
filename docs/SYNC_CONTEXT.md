# `agentkit-java` — Sync Context (SSoT)

Live wave status and quick-resume context for agents and contributors.

## Current State
- **Group / Package:** `io.github.willkergomes.agentkit`
- **Version:** `0.1.0` (released & tagged `v0.1.0`)
- **Java / Maven:** Eclipse Temurin `21.0.13.1` LTS · Maven Wrapper `3.3.4` (`Apache Maven 3.9.16`)
- **Remote:** `git@github.com:willkergomes/agentkit-java.git`
- **Current Wave:** Wave 5 — `v0.1.1` Hardening, Bugfixes & Governance (complete)
- **Next Wave:** None (ready for `v0.1.1` release)

## Locked Architectural Decisions
- **1A (`JsonCodec`)**: Built-in zero-dep RFC 8259 `SimpleJsonCodec` fallback + `JsonCodec` SPI via `ServiceLoader`.
- **2A (Quarkus)**: Full extension (`runtime` + `deployment`) with `@ConfigMapping`, CDI, and Native Image metadata in `v0.1.0`.
- **3A (Coordinates)**: `io.github.willkergomes.agentkit`.
- **4A (Spring)**: Spring Boot `4.2.1` + Spring AI `2.1.1` (Jackson 3 `tools.jackson.*`, `CallAdvisor` API).
- **Quarkus / LangChain4j**: Quarkus `3.40.2.1` LTS + `quarkus-langchain4j-bom:3.40.2.1` · standalone `langchain4j-bom:1.25.0`.

## Wave Checklist
- [x] **Wave 0 — Bootstrap, Governance, Specs & Multi-Module Skeleton** (`pom.xml`, `agentkit-bom`, module skeletons, `AGENTS.md`, `.agents/`, `specs/000..004`, `docs/`, `ci.yml`, `ArchitectureHealthTest`)
- [x] **Wave 1 — `agentkit-core:safety`** (`InputGuard`, `RegexInjectionDetector`, `wrapUntrustedText`, CPF/CNPJ/Luhn/email/phone/secret redactors, `>= 85%` JaCoCo)
- [x] **Wave 2A — `agentkit-core:budget`** (`ErrorKind`, `TokenEstimator`, EWMA/p50/p90, `CircuitBreaker`, `QuotaPacer`, `BudgetRouter`, `ActorQuotaGuard`, `GuardedBudgetRouter`, `TimeoutExecutor`, `InMemoryQuotaLedger`, `InMemoryActorQuotaStore`)
- [x] **Wave 2B — `agentkit-store-jdbc`** (`JdbcQuotaLedger`, `JdbcActorQuotaStore` with PostgreSQL, SQLite WAL, and H2 dialects, `>= 85%` JaCoCo)
- [x] **Wave 3 — `agentkit-core:structured` + `agentkit-json-jackson`** (`JsonCodec`, `SimpleJsonCodec`, `JacksonJsonCodec`, `JsonExtractor`, `PipeTableSerializer`, immutable normalizers, `DefaultPayloadMerger`, `StructuredPipeline`, `ConversationalDraftEngine`, `>= 85%` JaCoCo)
- [x] **Wave 4A — `agentkit-langchain4j` + `agentkit-spring-ai`** (`AgentKitInputGuardrail`, `AgentKitBudgetChatModel`, `LangChain4jRepairClient`, `AgentKitProperties`, `Jackson3JsonCodec`, `AgentKitMetrics`, `AgentKitSafetyCallAdvisor`, `AgentKitBudgetCallAdvisor`, `AgentKitAutoConfiguration`, Spring Boot `AutoConfiguration.imports`)
- [x] **Wave 4B — `agentkit-quarkus` + `agentkit-examples`** (`AgentKitConfig`, `AgentKitProducer`, `AgentKitProcessor`, `quarkus-extension.yaml`, `AgentKitQuarkusExtensionTest`, and 3 isolated offline zero-token examples: `example-standalone`, `example-spring-ai`, `example-quarkus`)
- [x] **Wave 5 — `v0.1.1` Hardening, Bugfixes & Governance** (`ProviderErrorClassifier` canonical 8-kind error classifier with 429 disambiguation and word-bounded auth matching, `JsonCodecs.defaultCodec()` lazy holder caching, `DefaultPayloadMerger` `ofShallow()`/`ofDeep()` factories and warning cleanup, `JdbcCalibrationSupport` extraction keeping `JdbcQuotaLedger` `< 500` lines, SQLite-only `ReentrantLock` scoping, `-Xlint:all,-processing,-serial` zero-warning gate, CI `permissions: { contents: read }`, and updated `.agents/` governance rules)
