# Wave 3 Executor Prompt — `agentkit-core:structured` & `agentkit-json-jackson`

Execute Wave 3 (`agentkit-core:structured` + `agentkit-json-jackson`) in `D:\Projects\api\agentkit-java` strictly following `specs/003-structured-spec.md`, `AGENTS.md`, and `.agents/EXECUTOR.md`.

## Block 1 — Scope & Files

### Files to Create
1. Versioned wave prompt archive (MUST be committed in Git):
   - `.agents/prompts/wave-03-structured.md` — save the full 3-block Wave 3 Executor Prompt cleanly in Markdown.
2. Production classes in `agentkit-core/src/main/java/io/github/willkergomes/agentkit/structured/`:
   - `JsonCodec.java` (SPI interface: `Map<String, Object> parseObject(String json)`, `Object parseValue(String json)`, `String stringify(Object value)`, `default String stringifyPretty(Object value) { return stringify(value); }`)
   - `SimpleJsonCodec.java` (zero-dependency RFC 8259 parser & serializer supporting objects as `LinkedHashMap`, arrays as `ArrayList`, strings with full escapes including `\uXXXX` and surrogate pairs, numbers as `Long`/`Double`, booleans, and `null`; throws `ExtractionException` or `IllegalArgumentException` on malformed JSON; supports compact `stringify` and indented `stringifyPretty`)
   - `JsonCodecs.java` (`defaultCodec()` discovering external `JsonCodec` via `ServiceLoader.load(JsonCodec.class)` and falling back to `SimpleJsonCodec.INSTANCE`)
   - `ExtractionException.java` (`extends RuntimeException` with `reason()` and `rawExcerpt()` capped at 500 chars)
   - `JsonExtractor.java` (`stripThinkingBlocks(String)` removing closed `(?is)<think\b[^>]*>.*?</think>` and trailing unclosed `(?is)<think\b[^>]*>.*$`; `extractJson(String rawText)` and overloads with `expectObject`, `stripThinking`, `JsonCodec` — strips UTF-8 BOM `\uFEFF`, unwraps markdown code fences, fast-paths direct parse, falls back to balanced `{...}` / `[...]` scanning while ignoring braces/brackets inside quoted strings and escaped quotes)
   - `PipeTableSerializer.java` (`serialize(...)` with options/overloads for `columns`, `title`, `maxRows` + `... (N more rows truncated)`, `omitEmptyColumns`, `nullRepr` (default `""`), escaping `|` -> `\|`, collapsing `\r`/`\n` to single space, clean numeric formatting max 4 decimals stripping trailing zeros & `-0.0 -> "0"`, lowercase `true`/`false`, empty rows returning `"(empty)"` or `title + "\n(empty)"`)
   - `Normalizer.java` (SPI `@FunctionalInterface`: `Map<String, Object> normalize(Map<String, Object> payload)`)
   - `Normalizers.java` (100% immutable deep-copy normalizers: `stripStrings(boolean recursive)`, `coerceListFields(Collection<String> fields)` supporting top-level and wildcard paths like `items.*.arms`, `coerceNumericFields(Collection<String> fields, Collection<String> asIntFields)` leaving booleans and unparseable strings untouched, `applyDefaults(Map<String, Object> defaults, boolean replaceNull)`, `dropUnknownKeys(Collection<String> allowedKeys)`, `chain(Normalizer...)` / `CompositeNormalizer`)
   - `PayloadMerger.java` (SPI: `Map<String, Object> merge(Map<String, Object> base, Map<String, Object> delta, Set<String> protectedKeys)`)
   - `DefaultPayloadMerger.java` (`deep` boolean option + restores every key in `protectedKeys` present in `base` without mutating caller inputs)
   - `Verifier.java` (SPI `@FunctionalInterface`: `VerificationResult verify(Map<String, Object> payload)`)
   - `RepairClient.java` (SPI `@FunctionalInterface`: `RepairResponse repair(String prompt, String thinkingLevel)`)
   - `RepairStage.java` (`enum`: `EXTRACT`, `VERIFY`)
   - `VerificationResult.java`, `RepairResponse.java`, `RepairAttempt.java`, `RepairConfig.java` (defaults: `maxAttempts=2`, `thinkingLevel="LOW"`, `maxRawExcerptChars=1500`, optional `promptTemplate`), `PipelineResult.java` (`succeeded()`)
   - `StructuredPipeline.java` (strict order: `Extract -> Normalize -> Merge(protectedKeys) -> Verify -> Stateless Targeted Repair (LOW)` sending only payload/excerpt + bullet errors, NO history; records every `RepairAttempt` telemetry; re-runs Extract -> Normalize -> Merge -> Verify on each attempt and stops on first success)
   - `DialogueStatus.java` (`enum`: `COLLECTING`, `DRAFT_READY`, `MAX_TURNS_REACHED`, `HANDLED_LOCALLY`)
   - `ChatMessage.java`, `LocalIntentResult.java`, `IntentRouter.java` (SPI `@FunctionalInterface`: `Optional<LocalIntentResult> route(String userMessage, Map<String, Object> currentDraft)`), `DraftModelClient.java` (SPI `@FunctionalInterface`: `RepairResponse complete(String prompt, String thinkingLevel)`), `DialogueConfig.java` (defaults: `maxTurns=6`, `historyWindow=4`, `maxMessageChars=500`, `thinkingLevel="LOW"`, `requiredFields`, `protectedKeys`, optional `promptTemplate`), `DialogueState.java`, `DialogueTurnResult.java`, `ConversationalDraftEngine.java`
3. Jackson 2 implementation in `agentkit-json-jackson`:
   - `agentkit-json-jackson/src/main/java/io/github/willkergomes/agentkit/json/jackson/JacksonJsonCodec.java` (implements `JsonCodec` using Jackson 2 `ObjectMapper` — no-arg constructor for `ServiceLoader` + constructor accepting custom `ObjectMapper`)
   - `agentkit-json-jackson/src/main/resources/META-INF/services/io.github.willkergomes.agentkit.structured.JsonCodec` (containing `io.github.willkergomes.agentkit.json.jackson.JacksonJsonCodec`)
   - `agentkit-json-jackson/src/test/java/io/github/willkergomes/agentkit/json/jackson/JacksonJsonCodecTest.java` (verifies round-trip, pretty stringify, malformed JSON handling, and `ServiceLoader` discovery via `JsonCodecs.defaultCodec()`)
4. Unit tests in `agentkit-core/src/test/java/io/github/willkergomes/agentkit/structured/`:
   - `SimpleJsonCodecAndExtractorTest.java`
   - `PipeTableAndNormalizersTest.java`
   - `StructuredPipelineTest.java`
   - `ConversationalDraftEngineTest.java`

### Files to Update
- `agentkit-json-jackson/pom.xml` — add JaCoCo `check-coverage` execution bound to `verify` enforcing `>= 0.85` `LINE` coverage ratio at `BUNDLE` level.
- `docs/SYNC_CONTEXT.md` — mark Wave 3 complete (`[x]`), set Current Wave = Wave 3 (completed), Next Wave = Wave 4 (`agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`, `agentkit-examples`).

### Explicitly Out of Scope
- Do NOT modify `safety`, `budget`, `agentkit-store-jdbc`, `agentkit-langchain4j`, `agentkit-spring-ai`, `agentkit-quarkus`, or `agentkit-examples`.
- Do NOT add any compile/runtime dependency to `agentkit-core`.
- Keep EVERY `.java` file in `agentkit-core` strictly `<= 500` lines (enforced by `ArchitectureHealthTest`).
- Do NOT run `git push`.

## Block 2 — Exact Contracts & Edge Cases
Read `specs/003-structured-spec.md` in full before coding:
1. `SimpleJsonCodec`: handle escaped quotes, backslashes, `\n`/`\r`/`\t`/`\b`/`\f`, `\uXXXX` unicode escapes, negative/scientific numbers, nested objects/arrays, whitespace, and throw `ExtractionException` on malformed input or trailing garbage.
2. `JsonExtractor`: strip UTF-8 BOM `\uFEFF`, closed `<think>...</think>` and unclosed `<think>...` to EOF, markdown code fences, and extract valid JSON embedded in prose (including braces inside JSON string values); reject non-object when `expectObject = true`.
3. `Normalizers`: never mutate caller maps/lists; `coerceListFields` handles `items.*.arms` cleanly; `coerceNumericFields` never converts `Boolean` or unparseable strings.
4. `StructuredPipeline`: first-pass valid output makes 0 `repairClient` calls; extract failure uses `RepairStage.EXTRACT` with raw excerpt capped at `maxRawExcerptChars`; verify failure uses `RepairStage.VERIFY` with pretty-printed JSON payload; `protectedKeys` are restored even after repair.
5. `ConversationalDraftEngine`: `turnCount >= maxTurns` returns `MAX_TURNS_REACHED` (`usedLlm = false`, 0 tokens); `IntentRouter` bypasses LLM (`HANDLED_LOCALLY`, 0 tokens) and applies optional `draftPatch` while preserving `protectedKeys`; `historyWindow` and `maxMessageChars` compress recent messages; `missingFields` checks null, blank strings, and empty collections/maps; `status` becomes `DRAFT_READY` when `missingFields` is empty.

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
3. Confirm ALL tests pass (`agentkit-core` + `agentkit-store-jdbc` + `agentkit-json-jackson`), `ArchitectureHealthTest` passes (horizontal isolation + 500-line ceiling), JaCoCo `check >= 85%` (`LINE`) passes on `agentkit-core`, `agentkit-store-jdbc`, and `agentkit-json-jackson`, Enforcer passes, and Spotless passes.
4. Update `docs/SYNC_CONTEXT.md` and create exactly 1 atomic English Conventional Commit:
   `feat(structured): implement JSON extractor, pipe tables, normalizers, repair pipeline, draft engine, and Jackson codec`
5. Return your report strictly in `(a) Files`, `(b) Verification`, `(c) Summary` format (with commit hash and `git status -sb`).
