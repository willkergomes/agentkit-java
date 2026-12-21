package io.github.willkergomes.agentkit.safety;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic zero-token input validator, PII/secret redactor, and XML envelope wrapper.
 */
public final class InputGuard {

    private static final Pattern TAG_PATTERN = Pattern.compile("\\A[A-Za-z][A-Za-z0-9_]*\\z");

    private final GuardConfig config;
    private final List<TextRedactor> redactors;
    private final InjectionDetector injectionDetector;

    /**
     * Creates an {@link InputGuard} with default config, default redactors, and regex detector.
     */
    public InputGuard() {
        this(GuardConfig.defaults(), Redactors.defaultRedactors(), new RegexInjectionDetector());
    }

    /**
     * Creates an {@link InputGuard} with custom {@code config} and default redactors/detector.
     */
    public InputGuard(GuardConfig config) {
        this(config, Redactors.defaultRedactors(), new RegexInjectionDetector());
    }

    /**
     * Creates an {@link InputGuard} with explicit config, redactor pipeline, and injection detector.
     */
    public InputGuard(
            GuardConfig config,
            List<TextRedactor> redactors,
            InjectionDetector injectionDetector) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.redactors =
                List.copyOf(Objects.requireNonNull(redactors, "redactors must not be null"));
        this.injectionDetector =
                Objects.requireNonNull(injectionDetector, "injectionDetector must not be null");
    }

    /**
     * Returns the active immutable {@link GuardConfig}.
     */
    public GuardConfig config() {
        return config;
    }

    /**
     * Escapes closing tags matching {@code </tag>} so untrusted text cannot break out of the envelope.
     */
    public static String wrapUntrustedText(String text, String tag) {
        Objects.requireNonNull(text, "text must not be null");
        if (tag == null || !TAG_PATTERN.matcher(tag).matches()) {
            throw new IllegalArgumentException(
                    "tag must be alphanumeric/underscore starting with a letter, got " + tag);
        }
        Pattern closingTag = Pattern.compile("(?i)</\\s*" + Pattern.quote(tag) + "\\s*>");
        Matcher matcher = closingTag.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String escapedMatch = matcher.group().replace("</", "&lt;/");
            matcher.appendReplacement(sb, Matcher.quoteReplacement(escapedMatch));
        }
        matcher.appendTail(sb);
        return "<" + tag + ">\n" + sb + "\n</" + tag + ">";
    }

    /**
     * Inspects {@code rawText} deterministically without calling an LLM.
     */
    public GuardResult inspect(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            if (!config.allowEmpty()) {
                return new GuardResult.Rejected(
                        GuardRejectionReason.EMPTY_INPUT,
                        "Input is empty or whitespace-only",
                        List.of());
            }
            String wrapped =
                    config.wrapUntrustedEnvelope()
                            ? wrapUntrustedText("", config.envelopeTag())
                            : "";
            return new GuardResult.Allowed("", wrapped, RedactionResult.empty(""), List.of());
        }

        if (rawText.length() > config.maxChars()) {
            return new GuardResult.Rejected(
                    GuardRejectionReason.MAX_CHARS_EXCEEDED,
                    "Input length " + rawText.length() + " exceeds maxChars " + config.maxChars(),
                    List.of());
        }

        List<String> lines = rawText.lines().toList();
        if (lines.size() > config.maxLines()) {
            return new GuardResult.Rejected(
                    GuardRejectionReason.MAX_LINES_EXCEEDED,
                    "Line count " + lines.size() + " exceeds maxLines " + config.maxLines(),
                    List.of());
        }

        if (hasRepeatedCharRun(rawText, config.maxRepeatedCharRun())) {
            return new GuardResult.Rejected(
                    GuardRejectionReason.SPAM_REPETITION,
                    "Detected repeated character run >= " + config.maxRepeatedCharRun(),
                    List.of());
        }

        List<String> nonEmpty =
                lines.stream()
                        .map(String::strip)
                        .filter(line -> !line.isEmpty())
                        .map(line -> line.toLowerCase(Locale.ROOT))
                        .toList();
        if (nonEmpty.size() >= config.minLinesForDuplicateCheck()) {
            long uniqueCount = Set.copyOf(nonEmpty).size();
            double duplicateRatio = 1.0 - ((double) uniqueCount / nonEmpty.size());
            if (duplicateRatio >= config.maxDuplicateLineRatio()) {
                return new GuardResult.Rejected(
                        GuardRejectionReason.SPAM_REPETITION,
                        String.format(
                                Locale.ROOT,
                                "Duplicate line ratio %.2f >= %.2f",
                                duplicateRatio,
                                config.maxDuplicateLineRatio()),
                        List.of());
            }
        }

        List<String> flags = List.copyOf(injectionDetector.detect(rawText));
        if (config.blockPromptInjection() && !flags.isEmpty()) {
            return new GuardResult.Rejected(
                    GuardRejectionReason.PROMPT_INJECTION,
                    "Injection signals detected: " + String.join(", ", flags),
                    flags);
        }

        RedactionResult redactions =
                config.redactPii()
                        ? Redactors.redactText(rawText, redactors)
                        : RedactionResult.empty(rawText);
        String sanitized = redactions.sanitizedText();
        String wrapped =
                config.wrapUntrustedEnvelope()
                        ? wrapUntrustedText(sanitized, config.envelopeTag())
                        : sanitized;

        return new GuardResult.Allowed(sanitized, wrapped, redactions, flags);
    }

    private static boolean hasRepeatedCharRun(String text, int threshold) {
        int run = 1;
        for (int i = 1; i < text.length(); i++) {
            if (text.charAt(i) == text.charAt(i - 1)) {
                run++;
                if (run >= threshold) {
                    return true;
                }
            } else {
                run = 1;
            }
        }
        return false;
    }
}
