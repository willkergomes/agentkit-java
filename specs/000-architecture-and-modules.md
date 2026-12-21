# Spec 000 — Architecture & Module Topology

## 1. Purpose
Define the multi-module Maven layout, BOM isolation strategy, architectural invariants, and consumption modes for `agentkit-java` (`0.1.0-SNAPSHOT`), migrating the three core pillars from Python `agentkit v0.4.0` (`safety`, `budget`, `structured`) to Java 21 LTS.

## 2. Module Graph
```text
agentkit-bom (internal coordinates only)
agentkit-core (0 compile deps; Java 21 stdlib only)
  ├── io.github.willkergomes.agentkit.safety
  ├── io.github.willkergomes.agentkit.budget
  ├── io.github.willkergomes.agentkit.structured
  └── io.github.willkergomes.agentkit.spi
agentkit-json-jackson  ──► agentkit-core, jackson-bom:2.23.1 (Jackson 2)
agentkit-store-jdbc    ──► agentkit-core (JDK java.sql; sqlite-jdbc/h2 test-only)
agentkit-langchain4j   ──► agentkit-core, langchain4j-bom:1.25.0
agentkit-spring-ai     ──► agentkit-core, spring-boot-dependencies:4.2.1, spring-ai-bom:2.1.1 (Jackson 3)
agentkit-quarkus       ──► aggregator
  ├── runtime (agentkit-quarkus)            ──► agentkit-core, agentkit-json-jackson, agentkit-langchain4j, quarkus-arc
  └── deployment (agentkit-quarkus-deployment) ──► agentkit-quarkus, quarkus-arc-deployment
agentkit-examples      ──► standalone, Spring Boot, and Quarkus offline zero-token demos
```

## 3. BOM Isolation Rules
- Root `pom.xml` manages ONLY Java 21 compiler target, JUnit `5.14.5`, ArchUnit `1.5.1`, JaCoCo `0.8.16`, Maven plugins, and internal `agentkit-*` versions.
- Framework BOMs (`spring-boot-dependencies`, `spring-ai-bom`, `quarkus-bom`, `quarkus-langchain4j-bom`, `langchain4j-bom`, `jackson-bom`) are imported strictly inside their respective adapter module POMs.
- `agentkit-bom` manages ONLY `io.github.willkergomes.agentkit:*` artifacts to guarantee zero classpath pollution.

## 4. ArchUnit & Enforcer Invariants
1. `agentkit-core` has ZERO compile-scope dependencies (`maven-enforcer-plugin` `bannedDependencies` banning `*:*` on `compile`).
2. `agentkit-core` never depends on `org.springframework..`, `io.quarkus..`, `dev.langchain4j..`, `com.fasterxml.jackson..`, `tools.jackson..`, or `java.sql..`.
3. Horizontal isolation inside `agentkit-core`:
   - `..safety..` MUST NOT depend on `..budget..` or `..structured..`.
   - `..budget..` MUST NOT depend on `..safety..` or `..structured..`.
   - `..structured..` MUST NOT depend on `..safety..` or `..budget..`.
4. Source file line cap: `500` lines default per `.java` file in `agentkit-core` (explicit exceptions documented in `ArchitectureHealthTest`).

## 5. Java 21 Engineering Idioms
- Immutable `record`s with compact-constructor validation (`Objects.requireNonNull`, range checks).
- `sealed interface` + exhaustive `switch` for closed outcome/decision hierarchies (`GuardResult`, etc.).
- Injectable `java.time.Clock` in all time-dependent components (never call `Instant.now()` directly without a `Clock`).
- `ReentrantLock` instead of `synchronized` around any I/O, JDBC, or blocking operation (Virtual-Thread safe).

## 6. Three First-Class Consumption Modes
1. **Standalone**: `agentkit-core` (+ optional `agentkit-store-jdbc` / `agentkit-json-jackson`) constructed directly via fluent builders in `main()`.
2. **Spring Boot + Spring AI**: `agentkit-spring-ai` starter configured via `application.yml` (`agentkit.safety.enabled`, `agentkit.budget.enabled`, `agentkit.structured.enabled`).
3. **Quarkus + LangChain4j**: `agentkit-quarkus` extension configured via `application.properties` (`@ConfigMapping(prefix = "agentkit")`) with GraalVM Native Image readiness.
