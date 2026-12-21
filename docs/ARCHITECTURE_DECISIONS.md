# Architecture Decision Records (`agentkit-java`)

## ADR-001: Java 21 LTS & Zero-Dependency Core
- **Status:** Accepted
- **Context:** Enterprise Java consumers run on Spring Boot, Quarkus, or plain JVM services. Pulling Jackson, HTTP clients, or Spring/Quarkus into core creates dependency conflicts and bloats minimal apps.
- **Decision:** Target Java 21 LTS (`--release 21`) and enforce zero compile-scope dependencies in `agentkit-core` via `maven-enforcer-plugin` (`bannedDependencies`). Enforce zero imports of Spring, Quarkus, LangChain4j, Jackson, or `java.sql` and strict horizontal isolation between `safety`, `budget`, and `structured` via ArchUnit.
- **Consequence:** `agentkit-core` drops cleanly into any Java 21+ classpath without transitive surprises.

## ADR-002: Built-In RFC 8259 `SimpleJsonCodec` + `JsonCodec` SPI
- **Status:** Accepted
- **Context:** `structured` needs JSON parsing and serialization without forcing callers to pull Jackson in standalone usage.
- **Decision:** Define `JsonCodec` SPI in `agentkit-core` with a compact built-in RFC 8259 fallback (`SimpleJsonCodec`, zero deps). Load external implementations via `ServiceLoader` when present (`agentkit-json-jackson` for Jackson 2, or framework-provided `JsonCodec` for Jackson 3 in Spring Boot 4).
- **Consequence:** `structured` works 100% standalone while seamlessly delegating to Jackson when available.

## ADR-003: Per-Adapter BOM Isolation
- **Status:** Accepted
- **Context:** Spring Boot `4.2.1` + Spring AI `2.1.1` require Jackson 3 (`tools.jackson.*`) and JUnit 6 (`6.1.3`), whereas Quarkus `3.40.2.1` LTS uses Jackson 2 (`com.fasterxml.jackson.*`) and JUnit 5. Importing both BOMs in the root `pom.xml` causes version collisions.
- **Decision:** Never import Spring Boot or Quarkus BOMs in the root `pom.xml`. Keep `agentkit-bom` limited strictly to `io.github.willkergomes.agentkit:*` artifacts. Import each framework BOM strictly inside its respective adapter module (`agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`).
- **Consequence:** Clean single-build reactor with zero cross-framework dependency leakage.

## ADR-004: Virtual-Thread Safety & Injectable `Clock`
- **Status:** Accepted
- **Context:** Java 21 Virtual Threads pin carrier threads on `synchronized` blocks performing I/O or waits. Wall-clock calls make quota/breaker tests flaky.
- **Decision:** Use `ReentrantLock` instead of `synchronized` for locks that may span I/O, JDBC, or blocking waits. Inject `java.time.Clock` into every time-dependent component (`CircuitBreaker`, `BudgetRouter`, `ActorQuotaGuard`, `QuotaPacer`, ledgers, stores).
- **Consequence:** Safe under Virtual Threads and 100% deterministic offline unit tests.

## ADR-005: Full Quarkus Extension (`runtime` + `deployment`) from v0.1.0
- **Status:** Accepted
- **Context:** Quarkus users expect build-time configuration (`@ConfigMapping`), CDI `@DefaultBean`/`@IfBuildProperty`, and GraalVM Native Image readiness out of the box.
- **Decision:** Structure `agentkit-quarkus` as a proper two-module Quarkus extension (`runtime` = `agentkit-quarkus`, `deployment` = `agentkit-quarkus-deployment`) with `@BuildStep` registration and `ReflectiveClassBuildItem` metadata starting in Wave 4.
- **Consequence:** Idiomatic Quarkus integration and native-image compatibility from `v0.1.0`.

## ADR-006: Pure JDBC Persistence Without ORM
- **Status:** Accepted
- **Context:** Requiring Hibernate/JPA or Spring Data to persist quota ledgers couples `agentkit-store-jdbc` to heavy runtime frameworks and slows startup.
- **Decision:** Implement `JdbcQuotaLedger` and `JdbcActorQuotaStore` using pure JDK `java.sql` over a standard `javax.sql.DataSource`, supporting PostgreSQL, SQLite WAL, and H2 with explicit dialect DDL and ACID transactions.
- **Consequence:** Minimal footprint, deterministic SQL behavior, and full compatibility with Spring, Quarkus, and standalone apps.
