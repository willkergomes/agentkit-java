package io.github.willkergomes.agentkit.safety;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic stdlib PII and secret redactors with checksum validators.
 */
public final class Redactors {

    private static final List<TextRedactor> DEFAULT_REDACTORS =
            List.of(
                    new SecretTokenRedactor(),
                    new EmailRedactor(),
                    new CreditCardRedactor(),
                    new CnpjRedactor(),
                    new CpfRedactor(),
                    new PhoneRedactor());

    private Redactors() {}

    /**
     * Returns the ordered default redactors (longer structured patterns before phone matching).
     */
    public static List<TextRedactor> defaultRedactors() {
        return DEFAULT_REDACTORS;
    }

    /**
     * Applies the default redactors sequentially to {@code text}.
     */
    public static RedactionResult redactText(String text) {
        return redactText(text, DEFAULT_REDACTORS);
    }

    /**
     * Applies {@code redactors} sequentially and returns sanitized text with positive counts.
     */
    public static RedactionResult redactText(String text, List<TextRedactor> redactors) {
        Objects.requireNonNull(text, "text must not be null");
        List<TextRedactor> active = redactors != null ? List.copyOf(redactors) : DEFAULT_REDACTORS;
        String current = text;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (TextRedactor redactor : active) {
            Objects.requireNonNull(redactor, "redactor must not be null");
            RedactionStep step = redactor.redact(current);
            current = step.sanitizedText();
            if (step.count() > 0) {
                counts.merge(redactor.name(), step.count(), Integer::sum);
            }
        }
        return new RedactionResult(current, counts);
    }

    private static RedactionStep replaceMatches(
            String text, Pattern pattern, String replacement, Predicate<String> validator) {
        Objects.requireNonNull(text, "text must not be null");
        Matcher matcher = pattern.matcher(text);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        while (matcher.find()) {
            String matched = matcher.group();
            if (validator.test(matched)) {
                count++;
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matched));
            }
        }
        if (count == 0) {
            return new RedactionStep(text, 0);
        }
        matcher.appendTail(sb);
        return new RedactionStep(sb.toString(), count);
    }

    private static String onlyDigits(String text) {
        StringBuilder digits = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '0' && ch <= '9') {
                digits.append(ch);
            }
        }
        return digits.toString();
    }

    private static boolean allEqualDigits(String digits) {
        char first = digits.charAt(0);
        for (int i = 1; i < digits.length(); i++) {
            if (digits.charAt(i) != first) {
                return false;
            }
        }
        return true;
    }

    static boolean isValidCpf(String digits) {
        if (digits.length() != 11 || allEqualDigits(digits)) {
            return false;
        }
        int s1 = 0;
        for (int i = 0; i < 9; i++) {
            s1 += (digits.charAt(i) - '0') * (10 - i);
        }
        int d1 = (s1 * 10) % 11;
        if (d1 == 10) {
            d1 = 0;
        }
        if ((digits.charAt(9) - '0') != d1) {
            return false;
        }
        int s2 = 0;
        for (int i = 0; i < 10; i++) {
            s2 += (digits.charAt(i) - '0') * (11 - i);
        }
        int d2 = (s2 * 10) % 11;
        if (d2 == 10) {
            d2 = 0;
        }
        return (digits.charAt(10) - '0') == d2;
    }

    static boolean isValidCnpj(String digits) {
        if (digits.length() != 14 || allEqualDigits(digits)) {
            return false;
        }
        int[] w1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] w2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum1 = 0;
        for (int i = 0; i < 12; i++) {
            sum1 += (digits.charAt(i) - '0') * w1[i];
        }
        int r1 = sum1 % 11;
        int d1 = r1 < 2 ? 0 : 11 - r1;
        if ((digits.charAt(12) - '0') != d1) {
            return false;
        }
        int sum2 = 0;
        for (int i = 0; i < 13; i++) {
            sum2 += (digits.charAt(i) - '0') * w2[i];
        }
        int r2 = sum2 % 11;
        int d2 = r2 < 2 ? 0 : 11 - r2;
        return (digits.charAt(13) - '0') == d2;
    }

    static boolean passesLuhn(String digits) {
        int len = digits.length();
        if (len < 13 || len > 19) {
            return false;
        }
        int total = 0;
        boolean doubleDigit = false;
        for (int i = len - 1; i >= 0; i--) {
            int val = digits.charAt(i) - '0';
            if (doubleDigit) {
                val *= 2;
                if (val > 9) {
                    val -= 9;
                }
            }
            total += val;
            doubleDigit = !doubleDigit;
        }
        return total % 10 == 0;
    }

    /**
     * Redacts common API keys and Bearer tokens.
     */
    public static final class SecretTokenRedactor implements TextRedactor {

        private static final String PLACEHOLDER = "[REDACTED_SECRET]";
        private static final List<Pattern> PATTERNS =
                List.of(
                        Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}\\b"),
                        Pattern.compile("\\bAIza[0-9A-Za-z_-]{20,}\\b"),
                        Pattern.compile(
                                "\\b(?:ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
                        Pattern.compile(
                                "\\bBearer\\s+[A-Za-z0-9._~+/=-]{16,}", Pattern.CASE_INSENSITIVE));

        @Override
        public String name() {
            return "secret_token";
        }

        @Override
        public RedactionStep redact(String text) {
            Objects.requireNonNull(text, "text must not be null");
            String current = text;
            int total = 0;
            for (Pattern pattern : PATTERNS) {
                RedactionStep step = replaceMatches(current, pattern, PLACEHOLDER, m -> true);
                current = step.sanitizedText();
                total += step.count();
            }
            return new RedactionStep(current, total);
        }
    }

    /**
     * Redacts email addresses.
     */
    public static final class EmailRedactor implements TextRedactor {

        private static final Pattern PATTERN =
                Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");

        @Override
        public String name() {
            return "email";
        }

        @Override
        public RedactionStep redact(String text) {
            return replaceMatches(text, PATTERN, "[REDACTED_EMAIL]", m -> true);
        }
    }

    /**
     * Redacts 13–19 digit card numbers passing the Luhn checksum.
     */
    public static final class CreditCardRedactor implements TextRedactor {

        private static final Pattern PATTERN =
                Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");

        @Override
        public String name() {
            return "credit_card";
        }

        @Override
        public RedactionStep redact(String text) {
            return replaceMatches(
                    text, PATTERN, "[REDACTED_CARD]", m -> passesLuhn(onlyDigits(m)));
        }
    }

    /**
     * Redacts Brazilian CNPJ numbers passing 2-digit check validation.
     */
    public static final class CnpjRedactor implements TextRedactor {

        private static final Pattern PATTERN =
                Pattern.compile("(?<!\\d)(?:\\d{2}\\.\\d{3}\\.\\d{3}/\\d{4}-\\d{2}|\\d{14})(?!\\d)");

        @Override
        public String name() {
            return "cnpj";
        }

        @Override
        public RedactionStep redact(String text) {
            return replaceMatches(
                    text, PATTERN, "[REDACTED_CNPJ]", m -> isValidCnpj(onlyDigits(m)));
        }
    }

    /**
     * Redacts Brazilian CPF numbers passing 2-digit mod-11 check validation.
     */
    public static final class CpfRedactor implements TextRedactor {

        private static final Pattern PATTERN =
                Pattern.compile("(?<!\\d)(?:\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}|\\d{11})(?!\\d)");

        @Override
        public String name() {
            return "cpf";
        }

        @Override
        public RedactionStep redact(String text) {
            return replaceMatches(text, PATTERN, "[REDACTED_CPF]", m -> isValidCpf(onlyDigits(m)));
        }
    }

    /**
     * Redacts Brazilian and international phone numbers (10–15 digits), avoiding prices and dates.
     */
    public static final class PhoneRedactor implements TextRedactor {

        private static final Pattern PATTERN =
                Pattern.compile(
                        "(?<!\\d)(?:\\+\\d{1,3}[\\s-]?)?(?:\\(\\d{2,3}\\)[\\s-]?|\\d{2}[\\s-])(?:\\d{4,5}[\\s-]?\\d{4})(?!\\d)");

        @Override
        public String name() {
            return "phone";
        }

        @Override
        public RedactionStep redact(String text) {
            return replaceMatches(
                    text,
                    PATTERN,
                    "[REDACTED_PHONE]",
                    m -> {
                        int len = onlyDigits(m).length();
                        return len >= 10 && len <= 15;
                    });
        }
    }
}
