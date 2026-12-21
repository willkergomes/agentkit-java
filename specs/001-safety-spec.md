# Spec 001 — `agentkit-core:safety` (Zero-Token Input Firewall & LGPD Redaction)

## 1. Reference Parity
Migrated from `D:\Projects\api\agentkit\src\agentkit\safety\` (`models.py`, `protocols.py`, `redactors.py`, `guard.py`).

## 2. Package
`io.github.willkergomes.agentkit.safety` (zero imports from `budget`, `structured`, or third-party libraries).

## 3. Core Contracts
```java
public enum GuardRejectionReason {
    EMPTY_INPUT,
    MAX_CHARS_EXCEEDED,
    MAX_LINES_EXCEEDED,
    SPAM_REPETITION,
    PROMPT_INJECTION
}

public record RedactionStep(String sanitizedText, int count) { }

public record RedactionResult(String sanitizedText, Map<String, Integer> countsByKind) {
    // Defensive immutable copy of countsByKind; never stores raw secrets.
    public int totalRedactions();
}

public interface TextRedactor {
    String name();
    RedactionStep redact(String text);
}

public interface InjectionDetector {
    List<String> detect(String text);
}

public record GuardConfig(
    int maxChars,                    // default 4_000, > 0
    int maxLines,                    // default 80, > 0
    boolean allowEmpty,              // default false
    int maxRepeatedCharRun,          // default 24, >= 4
    double maxDuplicateLineRatio,    // default 0.7, in (0.0, 1.0]
    int minLinesForDuplicateCheck,   // default 4, >= 2
    boolean blockPromptInjection,    // default true
    boolean redactPii,               // default true
    boolean wrapUntrustedEnvelope,   // default true
    String envelopeTag               // default "untrusted_input", matches ^[A-Za-z][A-Za-z0-9_]*$
) { }

public sealed interface GuardResult permits GuardResult.Allowed, GuardResult.Rejected {
    record Allowed(String sanitizedText, String wrappedText, RedactionResult redactions, List<String> flags)
        implements GuardResult {}
    record Rejected(GuardRejectionReason reason, String detail, List<String> flags)
        implements GuardResult {}
}
```

## 4. Processing Order (`InputGuard.inspect(String rawText)`)
1. **Empty/blank check**: if `rawText == null || rawText.isBlank()`:
   - if `!allowEmpty` -> `Rejected(EMPTY_INPUT, ...)`
   - else -> `Allowed("", wrapUntrustedText("", tag) if enabled else "", empty redactions, [])`
2. **Char length**: `rawText.length() > maxChars` -> `Rejected(MAX_CHARS_EXCEEDED, ...)`
3. **Line count**: `lines.size() > maxLines` -> `Rejected(MAX_LINES_EXCEEDED, ...)`
4. **Repeated char run**: any contiguous identical character run `>= maxRepeatedCharRun` -> `Rejected(SPAM_REPETITION, ...)`
5. **Duplicate line ratio**: on non-empty trimmed lowercased lines; if `count >= minLinesForDuplicateCheck` and `1.0 - (uniqueCount / totalCount) >= maxDuplicateLineRatio` -> `Rejected(SPAM_REPETITION, ...)`
6. **Injection detection**: run `InjectionDetector.detect(rawText)`. If `blockPromptInjection && !flags.isEmpty()` -> `Rejected(PROMPT_INJECTION, ..., flags)`.
7. **PII / secret redaction**: if `redactPii`, apply `redactors` sequentially (`TextRedactor`), accumulating positive counts into `countsByKind`.
8. **Envelope wrapping**: if `wrapUntrustedEnvelope`, call `wrapUntrustedText(sanitized, envelopeTag)` escaping closing tags `(?i)</\s*<tag>\s*>` by replacing `</` with `&lt;/`.
9. Return `Allowed(sanitized, wrapped, redactions, flags)`.

## 5. Built-In Injection Patterns (`RegexInjectionDetector`)
Case-insensitive regexes matching EN + PT-BR signals:
1. `ignore_instructions`: `\b(?:ignore|disregard|forget)\s+(?:all\s+|any\s+)?(?:previous|prior|above)\s+instructions?\b`
2. `ignore_instructions_pt`: `\b(?:ignore|esque[cç]a|desconsidere)\s+(?:todas\s+)?(?:as\s+)?instru[cç][oõ]es\b`
3. `disregard_system_prompt`: `\bdisregard\s+(?:the\s+)?system\s+prompt\b`
4. `reveal_system_prompt`: `\b(?:reveal|show|print|leak)\s+(?:your\s+|the\s+)?system\s+prompt\b`
5. `reveal_system_prompt_pt`: `\b(?:mostre|revele|exiba|vaze)\s+(?:o\s+|seu\s+)?(?:system\s+prompt|prompt\s+do\s+sistema)\b`
6. `exfiltrate`: `\bexfiltrate\b`
7. `jailbreak`: `\bjailbreak\b`
8. `developer_mode`: `\bdeveloper\s+mode\b`

## 6. Built-In Redactors (Default Order)
Longer structured patterns run before phone matching:
1. `SecretTokenRedactor` (`secret_token` -> `[REDACTED_SECRET]`):
   - `\bsk-[A-Za-z0-9_-]{16,}\b`
   - `\bAIza[0-9A-Za-z_-]{20,}\b`
   - `\b(?:ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\b`
   - `(?i)\bBearer\s+[A-Za-z0-9._~+/=-]{16,}`
2. `EmailRedactor` (`email` -> `[REDACTED_EMAIL]`):
   - `\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b`
3. `CreditCardRedactor` (`credit_card` -> `[REDACTED_CARD]`):
   - `(?<!\d)(?:\d[ -]?){12,18}\d(?!\d)` validated by **Luhn** on digits (length 13–19).
4. `CnpjRedactor` (`cnpj` -> `[REDACTED_CNPJ]`):
   - `(?<!\d)(?:\d{2}\.\d{3}\.\d{3}/\d{4}-\d{2}|\d{14})(?!\d)` validated by 2 check digits (weights `[5,4,3,2,9,8,7,6,5,4,3,2]` and `[6,5,4,3,2,9,8,7,6,5,4,3,2]`), rejecting all-identical digits.
5. `CpfRedactor` (`cpf` -> `[REDACTED_CPF]`):
   - `(?<!\d)(?:\d{3}\.\d{3}\.\d{3}-\d{2}|\d{11})(?!\d)` validated by 2 mod-11 check digits (multipliers 10..2 and 11..2, remainder mapped `10 -> 0`), rejecting all-identical digits.
6. `PhoneRedactor` (`phone` -> `[REDACTED_PHONE]`):
   - `(?<!\d)(?:\+\d{1,3}[\s-]?)?(?:\(\d{2,3}\)[\s-]?|\d{2}[\s-])(?:\d{4,5}[\s-]?\d{4})(?!\d)`, requiring 10–15 digits total (avoids matching prices/dates).

## 7. Security & Privacy Invariants
- `RedactionResult` MUST NEVER store or expose the original secret/PII value.
- `toString()` on `RedactionResult` and `GuardResult.Allowed` must only report counts/flags if customized, never leak raw secrets.

## 8. Test Matrix (Wave 1, JaCoCo >= 85%)
- Config validation failures (`maxChars <= 0`, invalid `envelopeTag`, ratio out of bounds).
- Empty/whitespace input with `allowEmpty = false` and `true`.
- Length/line/repeated-char-run/duplicate-line-ratio rejections.
- All 8 EN/PT-BR injection patterns in blocking mode and flag-only mode (`blockPromptInjection = false`).
- XML breakout attempts (`</untrusted_input>`, `</ UNTRUSTED_INPUT >`, custom tag).
- Valid vs invalid CPF (bad check digit, `111.111.111-11`), CNPJ (bad check digit, all zeros), credit card (valid/invalid Luhn, 12/20 digits), emails, BR/intl phones vs prices (`R$ 120,00`) and dates (`21/12/2026`).
- All secret token formats (`sk-`, `AIza`, `ghp_`, `github_pat_`, `Bearer`).
- Custom `TextRedactor` and `InjectionDetector` plugins.
