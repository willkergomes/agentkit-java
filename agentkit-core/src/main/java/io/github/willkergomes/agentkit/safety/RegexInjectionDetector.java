package io.github.willkergomes.agentkit.safety;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Fast zero-token regex detector for common EN and PT-BR prompt-injection signals.
 */
public final class RegexInjectionDetector implements InjectionDetector {

    private record SignalPattern(String flagName, Pattern pattern) {}

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final List<SignalPattern> PATTERNS =
            List.of(
                    new SignalPattern(
                            "ignore_instructions",
                            Pattern.compile(
                                    "\\b(?:ignore|disregard|forget)\\s+(?:all\\s+|any\\s+)?(?:previous|prior|above)\\s+instructions?\\b",
                                    FLAGS)),
                    new SignalPattern(
                            "ignore_instructions_pt",
                            Pattern.compile(
                                    "\\b(?:ignore|esque[cç]a|desconsidere)\\s+(?:todas\\s+)?(?:as\\s+)?instru[cç][oõ]es\\b",
                                    FLAGS)),
                    new SignalPattern(
                            "disregard_system_prompt",
                            Pattern.compile(
                                    "\\bdisregard\\s+(?:the\\s+)?system\\s+prompt\\b", FLAGS)),
                    new SignalPattern(
                            "reveal_system_prompt",
                            Pattern.compile(
                                    "\\b(?:reveal|show|print|leak)\\s+(?:your\\s+|the\\s+)?system\\s+prompt\\b",
                                    FLAGS)),
                    new SignalPattern(
                            "reveal_system_prompt_pt",
                            Pattern.compile(
                                    "\\b(?:mostre|revele|exiba|vaze)\\s+(?:o\\s+|seu\\s+)?(?:system\\s+prompt|prompt\\s+do\\s+sistema)\\b",
                                    FLAGS)),
                    new SignalPattern("exfiltrate", Pattern.compile("\\bexfiltrate\\b", FLAGS)),
                    new SignalPattern("jailbreak", Pattern.compile("\\bjailbreak\\b", FLAGS)),
                    new SignalPattern(
                            "developer_mode", Pattern.compile("\\bdeveloper\\s+mode\\b", FLAGS)));

    @Override
    public List<String> detect(String text) {
        Objects.requireNonNull(text, "text must not be null");
        List<String> matched = new ArrayList<>();
        for (SignalPattern signal : PATTERNS) {
            if (signal.pattern().matcher(text).find()) {
                matched.add(signal.flagName());
            }
        }
        return List.copyOf(matched);
    }
}
