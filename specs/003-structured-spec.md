# Spec 003 — `agentkit-core:structured` & `agentkit-json-jackson`

## 1. Reference Parity
Migrated from `D:\Projects\api\agentkit\src\agentkit\structured\` (`models.py`, `protocols.py`, `extractor.py`, `pipe_table.py`, `normalizers.py`, `pipeline.py`, `dialogue.py`).

## 2. Packages
- Core: `io.github.willkergomes.agentkit.structured` (zero imports from `safety`, `budget`, or third-party libraries).
- Jackson 2 module: `io.github.willkergomes.agentkit.json.jackson` (registers `JacksonJsonCodec` via `META-INF/services/io.github.willkergomes.agentkit.structured.JsonCodec`).

## 3. `JsonCodec` SPI & Default Resolution (Decision 1A)
```java
public interface JsonCodec {
    Map<String, Object> parseObject(String json);
    Object parseValue(String json);
    String stringify(Object value);
    default String stringifyPretty(Object value) { return stringify(value); }
}
```
- `SimpleJsonCodec`: built-in zero-dependency RFC 8259 parser/serializer in `agentkit-core` supporting objects (`LinkedHashMap`), arrays (`ArrayList`), strings (full `\uXXXX` escapes), numbers (`Long`/`Double`), booleans, and `null`.
- `JsonCodecs.defaultCodec()`: discovers `JsonCodec` via `ServiceLoader.load(JsonCodec.class)` (preferring external provider such as `JacksonJsonCodec`), falling back to `SimpleJsonCodec`.

## 4. `JsonExtractor`
- `stripThinkingBlocks(String text)`: removes closed `(?is)<think\b[^>]*>.*?</think>` and trailing unclosed `(?is)<think\b[^>]*>.*$` (handles truncated reasoning at EOF).
- `extractJson(String rawText, boolean expectObject, boolean stripThinking, JsonCodec codec)`:
  1. Reject null/empty after strip BOM (`\uFEFF`) + trim + optional `stripThinkingBlocks`.
  2. Unwrap markdown code fences (```` ```json ... ``` ```` or ```` ``` ... ``` ````).
  3. Fast path: decode candidate directly via `codec`.
  4. Fallback scan: locate first balanced JSON object (`{...}`) or array (`[...]`) ignoring braces inside quoted strings and escaped quotes; throw `ExtractionException(reason, rawExcerpt)` (excerpt capped at 500 chars) if none parses.

## 5. `PipeTableSerializer`
- Compact `|`-delimited rows for low-token prompts.
- Escapes `|` as `\|` and collapses `\r`/`\n` to single space.
- Clean numeric formatting (max 4 decimals, strips trailing zeros, `-0.0 -> "0"`), lowercase `true`/`false`, customizable `nullRepr` (default `""`).
- Options: explicit `columns`, `title`, `maxRows` (appends `... (N more rows truncated)`), `omitEmptyColumns`.
- Empty rows return `"(empty)"` (or `title + "\n(empty)"`).

## 6. Zero-Token Immutable Normalizers (`Normalizers`)
All normalizers return deep copies without mutating caller input:
- `stripStrings(recursive)`
- `coerceListFields(fields)` supporting top-level and wildcard paths (`items.*.arms`; scalar -> `[scalar]`, `null` -> `[]`, list -> copy).
- `coerceNumericFields(fields, asIntFields)` leaving booleans and unparseable strings untouched so `Verifier` catches them.
- `applyDefaults(defaults, replaceNull)`
- `dropUnknownKeys(allowedKeys)`
- `chain(Normalizer...)` (`CompositeNormalizer`)

## 7. `DefaultPayloadMerger` & `StructuredPipeline`
- `DefaultPayloadMerger(boolean deep)`: merges `base` + `delta`, then restores every key in `protectedKeys` that exists in `base`.
- `StructuredPipeline` strict execution order:
  1. **Extract** (`0` tokens)
  2. **Normalize** (`0` tokens)
  3. **Merge** with `protectedKeys` (`0` tokens, when `basePayload` provided)
  4. **Verify** (`0` tokens)
  5. **Stateless Targeted Repair** (only if extract or verify failed and `repairClient != null` and `maxAttempts > 0`): sends ONLY current payload/excerpt + bullet validation errors, `thinkingLevel = "LOW"` (configurable), NO conversation history; records full `RepairAttempt` telemetry (`attempt`, `stage`, `errorsSent`, `thinkingLevel`, `model`, `inputTokens`, `outputTokens`, `thinkingTokens`, `latencyMs`, `succeeded`, `error`). Re-runs steps 1–4 on each repair response; stops on first success.

## 8. `ConversationalDraftEngine`
- Immutable records: `ChatMessage(role, content)`, `LocalIntentResult(handled, replyText, draftPatch, intentName)`, `DialogueConfig(maxTurns, historyWindow, maxMessageChars, thinkingLevel, requiredFields, protectedKeys, promptTemplate)`, `DialogueState(turnCount, currentDraft, recentMessages, status)`, `DialogueTurnResult(...)`.
- `DialogueStatus`: `COLLECTING`, `DRAFT_READY`, `MAX_TURNS_REACHED`, `HANDLED_LOCALLY`.
- Step flow:
  1. If `turnCount >= maxTurns`: return `MAX_TURNS_REACHED` (`usedLlm = false`, 0 tokens).
  2. Evaluate optional `IntentRouter.route(userMessage, currentDraft)`. If handled: apply optional `draftPatch` respecting `protectedKeys`, compute `missingFields`, return `HANDLED_LOCALLY` (`usedLlm = false`, 0 tokens).
  3. Otherwise build prompt with `draftJson`, `missingFields`, truncated `historyWindow` (`maxMessageChars` per message), and latest `userMessage`; invoke `DraftModelClient.complete(prompt, thinkingLevel)` and run `StructuredPipeline`.
  4. Update `turnCount`, compressed `recentMessages`, deterministic `missingFields`, and set `DRAFT_READY` when `missingFields` is empty else `COLLECTING`.

## 9. Test Matrix (Wave 3, JaCoCo >= 85%)
- `SimpleJsonCodec` RFC 8259 round-trip (nested objects/arrays, escapes, unicode, numbers, booleans, nulls, malformed errors).
- `JacksonJsonCodec` parity + `ServiceLoader` auto-discovery.
- `JsonExtractor`: BOM, closed `<think>`, unclosed `<think>` to EOF, markdown fences, prose with braces inside strings, non-object rejection.
- `PipeTableSerializer`: empty, escaping, newlines, floats, `omitEmptyColumns`, `maxRows` truncation.
- All normalizers + immutability check + `items.*.arms` wildcard + `CompositeNormalizer`.
- `StructuredPipeline`: first-pass success (0 repair calls), extract repair, verify repair, `protectedKeys` preserved after repair, max attempts exhausted, telemetry recorded.
- `ConversationalDraftEngine`: `maxTurns` hard cap, `IntentRouter` 0-token bypass, history window & message truncation, `DRAFT_READY` detection, `protectedKeys` preservation.
