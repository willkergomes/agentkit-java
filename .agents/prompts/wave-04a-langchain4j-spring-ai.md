# Wave 4A Executor Prompt — `agentkit-langchain4j` & `agentkit-spring-ai`

Execute Wave 4A (`agentkit-langchain4j` + `agentkit-spring-ai`) in `D:\Projects\api\agentkit-java` strictly following `specs/004-adapters-spring-quarkus-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-04a-langchain4j-spring-ai.md` — save the full 3-block Wave 4A Executor Prompt cleanly in Markdown.
2. Production classes in `agentkit-langchain4j/src/main/java/io/github/willkergomes/agentkit/langchain4j/`:
   - `AgentKitInputGuardrail.java` (implements LangChain4j `InputGuardrail` delegating to `InputGuard`; on `Rejected`, fails the guardrail with rejection reason/detail without leaking raw secrets; on `Allowed`, replaces user message text with `wrappedText`)
   - `AgentKitBudgetChatModel.java` (decorator over LangChain4j `ChatModel` supporting `BudgetRouter` or `GuardedBudgetRouter` + optional actor/plan/scope resolver; performs pre-flight `planCall`, throws a clean exception on `DENY`/`DENY_ACTOR_QUOTA`, delegates to underlying `ChatModel`, records actual `TokenUsage`, maps exceptions to `ErrorKind` and calls `recordError` so `MODEL_NOT_FOUND` rolls back pacer and actor reservation is released on failure)
   - `LangChain4jRepairClient.java` (implements `RepairClient` over a LangChain4j `ChatModel`, returning `RepairResponse` with token counts & latency)
   - `AgentKitBudgetRejectedException.java` (clean runtime exception carrying `RoutingAction`, reason, and `waitSeconds`)
3. Tests in `agentkit-langchain4j/src/test/java/io/github/willkergomes/agentkit/langchain4j/`:
   - `LangChain4jAdaptersTest.java` (offline zero-token tests with fake `ChatModel`: guardrail allow/redact/reject, budget allow/deny/actor-deny/error-classification/reservation-release, repair client)
4. Production classes in `agentkit-spring-ai/src/main/java/io/github/willkergomes/agentkit/springai/`:
   - `AgentKitProperties.java` (`@ConfigurationProperties(prefix = "agentkit")` with nested `Safety` [`enabled=true`, `GuardConfig` properties], `Budget` [`enabled=false`], `Structured` [`enabled=true`])
   - `Jackson3JsonCodec.java` (implements `JsonCodec` adapting Spring Boot 4's Jackson 3 `tools.jackson.databind.json.JsonMapper` with zero Jackson 2 dependency)
   - `AgentKitMetrics.java` (optional Micrometer `MeterRegistry` metrics helper: `agentkit.safety.redactions`, `agentkit.safety.rejections`, `agentkit.budget.decisions`, `agentkit.budget.tokens`)
   - `AgentKitGuardException.java` (clean runtime exception for rejected prompts carrying `GuardRejectionReason` and flags, NEVER raw secrets)
   - `AgentKitBudgetException.java` (clean runtime exception for denied budget/actor-quota decisions carrying `RoutingAction`, reason, `waitSeconds`)
   - `AgentKitSafetyCallAdvisor.java` (implements Spring AI 2.1 `CallAdvisor`: intercepts `ChatClientRequest`, runs `InputGuard` on user text, records metrics if present, throws `AgentKitGuardException` on `Rejected`, replaces user text with `wrappedText` on `Allowed` before calling `callAdvisorChain.nextCall(...)`)
   - `AgentKitBudgetCallAdvisor.java` (implements Spring AI 2.1 `CallAdvisor`: pre-flight check via `BudgetRouter`/`GuardedBudgetRouter`, throws `AgentKitBudgetException` on `DENY`/`DENY_ACTOR_QUOTA`, calls `nextCall(...)`, records `ActualUsage` + metrics on success, calls `recordError` on exception)
   - `AgentKitAutoConfiguration.java` (`@AutoConfiguration`, `@EnableConfigurationProperties(AgentKitProperties.class)`, `@ConditionalOnProperty` per pillar: `agentkit.safety.enabled` [default `true`], `agentkit.budget.enabled` [default `false`], `agentkit.structured.enabled` [default `true`]; `@ConditionalOnMissingBean` on all beans; `Jackson3JsonCodec` conditional on `JsonMapper` class/bean; `AgentKitMetrics` conditional on `MeterRegistry` class/bean)
5. Spring Boot AutoConfiguration registration:
   - `agentkit-spring-ai/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
6. Tests in `agentkit-spring-ai/src/test/java/io/github/willkergomes/agentkit/springai/`:
   - `AgentKitSpringAiAutoConfigurationTest.java` (uses `ApplicationContextRunner` to verify default & toggled `agentkit.{safety,budget,structured}.enabled`, `AgentKitSafetyCallAdvisor` & `AgentKitBudgetCallAdvisor` offline with fake `ChatClientRequest`/`CallAdvisorChain` or `ChatModel`, `Jackson3JsonCodec`, and Micrometer `SimpleMeterRegistry`)

### Files to Update
- `agentkit-spring-ai/pom.xml` — add any needed compile/optional (`tools.jackson.core:jackson-databind` optional) and test dependencies (`org.springframework.boot:spring-boot-test` or `spring-boot-starter-test`, `io.micrometer:micrometer-core` in test) while keeping BOM isolation strictly local to `agentkit-spring-ai`.
- `docs/SYNC_CONTEXT.md` — split Wave 4 into Wave 4A (`[x]`) and Wave 4B (`agentkit-quarkus` + `agentkit-examples`, `[ ]`), set Current Wave = Wave 4A (completed), Next Wave = Wave 4B.

### Explicitly Out of Scope
- Do NOT modify `agentkit-core`, `agentkit-store-jdbc`, `agentkit-json-jackson`, `agentkit-quarkus`, `agentkit-examples`, or root `pom.xml` (unless strictly required for Surefire/JUnit 6 compatibility in `agentkit-spring-ai`, and even then override Surefire locally inside `agentkit-spring-ai/pom.xml` rather than root!).
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases
Read `specs/004-adapters-spring-quarkus-spec.md` first.
1. **Verify real JAR APIs first with `javap`**: before writing adapter code, inspect the actual compiled classes in `C:\Users\Will\.m2\repository` for:
   - `dev.langchain4j.guardrail.InputGuardrail` and `dev.langchain4j.model.chat.ChatModel` (LangChain4j `1.25.0`)
   - `org.springframework.ai.chat.client.advisor.api.CallAdvisor`, `CallAdvisorChain`, `ChatClientRequest`, `ChatClientResponse` (Spring AI `2.1.1`)
   - `tools.jackson.databind.json.JsonMapper` (Jackson 3 from Spring Boot `4.2.1`)
2. **Use `CallAdvisor`, NOT `CallAroundAdvisor`**: Spring AI 2.1 uses `CallAdvisor`.
3. **Privacy**: `AgentKitInputGuardrail` and `AgentKitSafetyCallAdvisor` must NEVER include raw secrets/PII in exception messages or logs.
4. **BOM Isolation**: `agentkit-spring-ai` imports `spring-boot-dependencies:4.2.1` (which brings JUnit 6.1.3) locally; ensure `.\mvnw.cmd -B verify` executes and passes tests in ALL modules (`agentkit-core`, `agentkit-store-jdbc`, `agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`).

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
3. Confirm ALL tests pass across all modules (`core`, `store-jdbc`, `json-jackson`, `langchain4j`, `spring-ai`), Enforcer passes, ArchUnit passes, JaCoCo passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and create exactly 1 atomic English Conventional Commit:
   `feat(adapters): implement LangChain4j and Spring AI 2.1 adapters with auto-configuration`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
