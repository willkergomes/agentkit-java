# Wave 4B Executor Prompt — `agentkit-quarkus` & `agentkit-examples`

Execute Wave 4B (`agentkit-quarkus` + `agentkit-examples`) in `D:\Projects\api\agentkit-java` strictly following `specs/004-adapters-spring-quarkus-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-04b-quarkus-and-examples.md` — save the full 3-block Wave 4B Executor Prompt cleanly in Markdown.
2. Quarkus Extension Runtime (`agentkit-quarkus/runtime`):
   - `agentkit-quarkus/runtime/src/main/java/io/github/willkergomes/agentkit/quarkus/runtime/AgentKitConfig.java` (`@ConfigMapping(prefix = "agentkit")`, `@ConfigRoot(phase = ConfigPhase.BUILD_AND_RUN_TIME_FIXED)` or `RUN_TIME` per Quarkus `3.40.2.1` real API; nested groups `safety` [`enabled=true`, `GuardConfig` fields], `budget` [`enabled=false`], `structured` [`enabled=true`])
   - `agentkit-quarkus/runtime/src/main/java/io/github/willkergomes/agentkit/quarkus/runtime/AgentKitProducer.java` (`@ApplicationScoped` with `@Produces @DefaultBean` methods for `GuardConfig`, `InputGuard`, `AgentKitInputGuardrail`, `JsonCodec`, `QuotaLedger`, `Clock`, toggled via `@IfBuildProperty` / config)
   - `agentkit-quarkus/runtime/src/main/resources/META-INF/quarkus-extension.yaml` (extension descriptor for `agentkit-quarkus`)
3. Quarkus Extension Deployment (`agentkit-quarkus/deployment`):
   - `agentkit-quarkus/deployment/src/main/java/io/github/willkergomes/agentkit/quarkus/deployment/AgentKitProcessor.java` (`@BuildStep` registering `FeatureBuildItem("agentkit")`, `AdditionalBeanBuildItem` for `AgentKitProducer`, and `ReflectiveClassBuildItem` for core models/records and `JacksonJsonCodec` for GraalVM Native Image readiness)
   - `agentkit-quarkus/deployment/src/test/java/io/github/willkergomes/agentkit/quarkus/deployment/AgentKitQuarkusExtensionTest.java` (using `QuarkusUnitTest` if cleanly supported in `3.40.2.1`, or verifying processor build items + CDI wiring & property toggles cleanly offline)
4. 3 Isolated Offline Zero-Token Examples under `agentkit-examples` (convert `agentkit-examples/pom.xml` to `packaging=pom` aggregator so each example preserves strict BOM isolation):
   - `agentkit-examples/example-standalone/`:
     - `pom.xml` (depends on `agentkit-core`, `agentkit-store-jdbc`, `agentkit-json-jackson`, `h2` / `sqlite-jdbc`)
     - `src/main/java/io/github/willkergomes/agentkit/examples/standalone/StandaloneExampleApp.java` (zero framework: exercises `InputGuard`, `GuardedBudgetRouter` + `JdbcQuotaLedger`/`JdbcActorQuotaStore` on H2/SQLite WAL, `StructuredPipeline`, `ConversationalDraftEngine` offline)
     - `src/test/java/io/github/willkergomes/agentkit/examples/standalone/StandaloneExampleTest.java`
   - `agentkit-examples/example-spring-ai/`:
     - `pom.xml` (locally imports `spring-boot-dependencies:4.2.1` + `spring-ai-bom:2.1.1`; depends on `agentkit-spring-ai`)
     - `src/main/java/io/github/willkergomes/agentkit/examples/springai/SpringAiExampleApp.java` (demonstrates `AgentKitAutoConfiguration`, `AgentKitSafetyCallAdvisor`, `AgentKitBudgetCallAdvisor`, `Jackson3JsonCodec` offline with a fake `ChatModel`)
     - `src/main/resources/application.yml`
     - `src/test/java/io/github/willkergomes/agentkit/examples/springai/SpringAiExampleTest.java`
   - `agentkit-examples/example-quarkus/`:
     - `pom.xml` (locally imports `quarkus-bom:3.40.2.1`; depends on `agentkit-quarkus`, `agentkit-langchain4j`)
     - `src/main/java/io/github/willkergomes/agentkit/examples/quarkus/QuarkusExampleApp.java` (demonstrates `agentkit-quarkus` + `AgentKitInputGuardrail` + `AgentKitBudgetChatModel` + `LangChain4jRepairClient` offline with a fake `ChatModel`)
     - `src/main/resources/application.properties`
     - `src/test/java/io/github/willkergomes/agentkit/examples/quarkus/QuarkusExampleTest.java`

### Files to Update
- `agentkit-quarkus/runtime/pom.xml` and `agentkit-quarkus/deployment/pom.xml` — add `quarkus-extension-maven-plugin` / `quarkus-junit5-internal` (test) or needed Quarkus dependencies while keeping BOMs strictly inside `agentkit-quarkus/pom.xml`.
- `agentkit-examples/pom.xml` — convert to `packaging=pom` aggregating `example-standalone`, `example-spring-ai`, `example-quarkus` (remove the old placeholder `agentkit-examples/src/main/java/.../package-info.java` since it is now a `pom` aggregator).
- `README.md` — add concise quick-start snippets for all 3 consumption modes (Standalone, Spring Boot 4 + Spring AI 2, Quarkus 3.40 + LangChain4j) and example instructions.
- `docs/SYNC_CONTEXT.md` — mark Wave 4B complete (`[x]`), set Current Wave = Wave 4B (`v0.1.0` complete).

### Explicitly Out of Scope
- Do NOT modify `agentkit-core`, `agentkit-store-jdbc`, `agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`, or root `pom.xml`.
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases
Read `specs/004-adapters-spring-quarkus-spec.md` first.
1. **Inspect real Quarkus `3.40.2.1` JARs via `javap` before coding**: check exact packages/signatures for `io.smallrye.config.ConfigMapping`, `io.smallrye.config.WithDefault`, `io.quarkus.runtime.annotations.ConfigRoot`, `io.quarkus.runtime.annotations.ConfigPhase`, `io.quarkus.arc.DefaultBean`, `io.quarkus.arc.properties.IfBuildProperty`, `io.quarkus.deployment.annotations.BuildStep`, `io.quarkus.deployment.builditem.FeatureBuildItem`, `io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem`, `io.quarkus.arc.deployment.AdditionalBeanBuildItem`, and `io.quarkus.test.QuarkusUnitTest`.
2. **BOM Isolation**: each example submodule imports ONLY its own framework BOM (`example-spring-ai` -> Spring Boot 4.2.1 + Spring AI 2.1.1; `example-quarkus` -> Quarkus 3.40.2.1; `example-standalone` -> zero framework BOMs).
3. **100% Offline & Zero-Token**: every example and test runs deterministically with zero external network calls or API keys.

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
3. Confirm ALL reactor modules succeed (`BUILD SUCCESS`), ALL JUnit tests across all modules pass (including `agentkit-quarkus` deployment tests and all 3 example smoke tests), ArchUnit passes, JaCoCo `>= 85%` passes on core/jdbc/jackson, Enforcer passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and `README.md`, and create exactly 1 atomic English Conventional Commit:
   `feat(quarkus,examples): implement Quarkus 3.40 extension and offline examples for all consumption modes`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
