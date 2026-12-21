# Wave 1 Executor Prompt — `agentkit-core:safety`

Execute Wave 1 (`agentkit-core:safety`) in `agentkit-java` strictly following `specs/001-safety-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git, NOT gitignored):
   - `.agents/prompts/wave-01-safety.md` — save the full 3-block Wave 1 Executor Prompt (Scope & Files, Exact Contracts & Edge Cases, Verification Gate) cleanly formatted in Markdown for versioned history and remote reuse (e.g. Google AI Studio).
2. Production classes in `agentkit-core/src/main/java/io/github/willkergomes/agentkit/safety/`:
   - `GuardRejectionReason.java` (`enum`: `EMPTY_INPUT`, `MAX_CHARS_EXCEEDED`, `MAX_LINES_EXCEEDED`, `SPAM_REPETITION`, `PROMPT_INJECTION`)
   - `RedactionStep.java` (`record RedactionStep(String sanitizedText, int count)`)
   - `RedactionResult.java` (`record RedactionResult(String sanitizedText, Map<String, Integer> countsByKind)` with defensive immutable `Map.copyOf`, `empty(String)` helper, `totalRedactions()`, and NEVER storing or exposing raw secrets)
   - `TextRedactor.java` (`interface` with `String name()` and `RedactionStep redact(String text)`)
   - `InjectionDetector.java` (`interface` with `List<String> detect(String text)`)
   - `GuardConfig.java` (`record` with compact-constructor validation matching `specs/001-safety-spec.md` + `defaults()` static factory + fluent `Builder`)
   - `GuardResult.java` (`sealed interface` permitting `Allowed(String sanitizedText, String wrappedText, RedactionResult redactions, List<String> flags)` and `Rejected(GuardRejectionReason reason, String detail, List<String> flags)` with defensive `List.copyOf` and `boolean allowed()` convenience method)
   - `RegexInjectionDetector.java` (implements `InjectionDetector` with all 8 case-insensitive EN + PT-BR patterns from `specs/001-safety-spec.md`)
   - `Redactors.java` (utility + built-in implementations: `SecretTokenRedactor`, `EmailRedactor`, `CreditCardRedactor` [Luhn 13–19 digits], `CnpjRedactor` [2 check digits, rejects all-equal digits], `CpfRedactor` [2 check digits, rejects all-equal digits], `PhoneRedactor` [10–15 digits, avoids prices/dates], `defaultRedactors()`, `redactText(String, List<TextRedactor>)`)
   - `InputGuard.java` (`inspect(String rawText)`, `wrapUntrustedText(String text, String tag)`, constructors with defaults and custom config/redactors/detector)
3. Unit tests in `agentkit-core/src/test/java/io/github/willkergomes/agentkit/safety/`:
   - `RedactorsTest.java`
   - `InputGuardTest.java`

### Files to Update
- `.agents/EXECUTOR.md` — add to the Mandatory Pre-Report Checklist / workflow that each wave's 3-block prompt is kept versioned under `.agents/prompts/wave-XX-<name>.md` (committed in Git) so prompts remain reproducible and reusable in remote tools (e.g. Google AI Studio).
- `.agents/ORCHESTRATOR_ARCHITECT.md` — note that every wave handoff prompt is archived in `.agents/prompts/wave-XX-<name>.md`.
- `agentkit-core/pom.xml` — add a JaCoCo `check` execution bound to `verify` enforcing `>= 0.85` `LINE` coverage ratio at `BUNDLE` level.
- `docs/SYNC_CONTEXT.md` — mark Wave 1 complete and set Next Wave to Wave 2 (`agentkit-core:budget` + `agentkit-store-jdbc`).

### Explicitly Out of Scope
- Do NOT touch `budget`, `structured`, `agentkit-store-jdbc`, `agentkit-json-jackson`, `agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`, or `agentkit-examples`.
- Do NOT add any compile/runtime dependency to `agentkit-core`.
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases

Read `specs/001-safety-spec.md` in full before coding and match every detail 100%:
1. `InputGuard.inspect(String rawText)` strict order:
   - Empty/blank (`rawText == null || rawText.isBlank()`): if `!allowEmpty` -> `Rejected(EMPTY_INPUT, ...)`, else `Allowed("", wrappedEmpty, emptyRedactions, List.of())`.
   - `rawText.length() > maxChars` -> `Rejected(MAX_CHARS_EXCEEDED, ...)`.
   - `lines.size() > maxLines` (via `rawText.lines().toList()`) -> `Rejected(MAX_LINES_EXCEEDED, ...)`.
   - Contiguous repeated char run `>= maxRepeatedCharRun` -> `Rejected(SPAM_REPETITION, ...)`.
   - Non-empty trimmed lowercased (`Locale.ROOT`) duplicate line ratio: if `nonEmpty.size() >= minLinesForDuplicateCheck` and `1.0 - ((double) uniqueCount / nonEmpty.size()) >= maxDuplicateLineRatio` -> `Rejected(SPAM_REPETITION, ...)`.
   - `injectionDetector.detect(rawText)`: if `blockPromptInjection && !flags.isEmpty()` -> `Rejected(PROMPT_INJECTION, ..., flags)`. If `!blockPromptInjection`, allow and include `flags` in `Allowed`.
   - If `redactPii`, run `Redactors.redactText(rawText, redactors)` (default order: `SecretToken` -> `Email` -> `CreditCard` -> `Cnpj` -> `Cpf` -> `Phone`, storing only counts `> 0`).
   - If `wrapUntrustedEnvelope`, call `wrapUntrustedText(sanitized, envelopeTag)` escaping `(?i)</\s*<tag>\s*>` by replacing `</` with `&lt;/` so user input cannot break out of `<tag>\n...\n</tag>`.
2. `GuardConfig` validation in compact constructor:
   - `maxChars > 0`, `maxLines > 0`, `maxRepeatedCharRun >= 4`, `0.0 < maxDuplicateLineRatio <= 1.0`, `minLinesForDuplicateCheck >= 2`, `envelopeTag != null && envelopeTag.matches("^[A-Za-z][A-Za-z0-9_]*$")`.
3. `RedactionResult` must NEVER store or log original secrets/PII.
4. Keep every `.java` file in `agentkit-core` well under the 500-line ceiling enforced by `ArchitectureHealthTest`.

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
3. Confirm ALL tests pass (`RedactorsTest`, `InputGuardTest`, `ArchitectureHealthTest`), JaCoCo `check >= 85%` passes on `agentkit-core`, Enforcer passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and create exactly 1 atomic English Conventional Commit:
   `feat(safety): implement zero-token InputGuard and LGPD PII/secret redactors`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
