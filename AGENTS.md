# AgentKit Java — Engineering Rules

Read `docs/SYNC_CONTEXT.md` for live wave status (SSoT) and `specs/` for contracts.
Roles: `.agents/ORCHESTRATOR_ARCHITECT.md` (read-only design/review) and `.agents/EXECUTOR.md` (scoped execution).

## Non-Negotiable Constraints
- **Java 21 LTS & Zero-Dep Core**: `agentkit-core` has ZERO compile-scope dependencies (Java 21 stdlib only). Optional integrations live in separate modules (`json-jackson`, `store-jdbc`, `langchain4j`, `spring-ai`, `quarkus`).
- **Clean Architecture & Module Isolation**: `agentkit-core` never imports Spring, Quarkus, LangChain4j, Jackson, or `java.sql`. Packages `safety`, `budget`, and `structured` never import each other (enforced by ArchUnit).
- **Modern Java 21 & Virtual-Thread Safety**: Use immutable `record`s, `sealed interface`s + exhaustive `switch`, injectable `java.time.Clock`, `Objects.requireNonNull`, and `ReentrantLock` instead of `synchronized` around I/O or waits.
- **Security & Cost Safety**: Never store/log raw secrets in `RedactionResult`. Never retry fatal quota/spend-cap errors blindly. `DENY_ACTOR_QUOTA` must never mutate provider circuit breakers.
- **Per-Adapter BOM Isolation**: Root `pom.xml` never imports Spring Boot or Quarkus BOMs; each adapter module imports its own framework BOM locally.

## Spec-Driven Workflow & Verification
- Before starting a new wave or changing public SPI signatures, align on the matching `specs/*.md` contract and wait for approval.
- Offline-first testing: every feature ships with deterministic zero-token JUnit 5 tests (`>= 85%` JaCoCo coverage gate on core/jdbc in Waves 1–3).
- Run `./mvnw -B verify` (includes ArchUnit, enforcer, Spotless, JUnit 5) before marking any wave complete.
- Update `docs/SYNC_CONTEXT.md` when a wave finishes.

## Git Hygiene
- **1 atomic English Conventional Commit per wave** (e.g., `feat(safety): ...`, `chore(bootstrap): ...`).
- Never commit failing tests or temporary artifacts; never `git push` unless explicitly requested.

## Documentation Tiering (Token Economy)
- **Hot** (load first): `AGENTS.md`, `docs/SYNC_CONTEXT.md`.
- **Warm** (load on demand): `specs/*.md`, `docs/ARCHITECTURE_DECISIONS.md`, `README.md`.
- **Cold** (`docs/vault/`): NEVER read automatically unless explicitly requested.
