package io.github.willkergomes.agentkit.safety;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RedactorsTest {

    @Test
    void redactsAllSupportedSecretTokenFormats() {
        String openAi = "sk-proj1234567890abcdef";
        String google = "AIzaSyA1234567890bcdefghij";
        String ghp = "ghp_1234567890abcdefghij1234";
        String ghPat = "github_pat_1234567890abcdefghij12";
        String bearer = "bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9=";

        String input =
                String.join(
                        " ",
                        "openai=" + openAi,
                        "google=" + google,
                        "ghp=" + ghp,
                        "pat=" + ghPat,
                        "auth=" + bearer);

        RedactionResult result = Redactors.redactText(input);

        assertEquals(5, result.totalRedactions());
        assertEquals(Map.of("secret_token", 5), result.countsByKind());
        assertFalse(result.sanitizedText().contains(openAi));
        assertFalse(result.sanitizedText().contains(google));
        assertFalse(result.sanitizedText().contains(ghp));
        assertFalse(result.sanitizedText().contains(ghPat));
        assertFalse(result.sanitizedText().contains("eyJhbGci"));
        assertTrue(result.sanitizedText().contains("[REDACTED_SECRET]"));
        assertFalse(result.toString().contains(openAi));
        assertFalse(result.toString().contains("sanitizedText"));
    }

    @Test
    void leavesShortNonSecretTokensUntouched() {
        String input = "Token sk-short and Bearer abc and AIza123";
        RedactionResult result = Redactors.redactText(input);

        assertEquals(0, result.totalRedactions());
        assertTrue(result.countsByKind().isEmpty());
        assertEquals(input, result.sanitizedText());
    }

    @Test
    void redactsEmails() {
        String input = "Contact alice.silva+test@example.com.br or bob@corp.io for help.";
        RedactionResult result = Redactors.redactText(input);

        assertEquals(
                "Contact [REDACTED_EMAIL] or [REDACTED_EMAIL] for help.",
                result.sanitizedText());
        assertEquals(Map.of("email", 2), result.countsByKind());
    }

    @Test
    void validatesCreditCardsWithLuhnAndLengthBounds() {
        String valid16 = "4111 1111 1111 1111";
        String valid13 = "4000000000006";
        String valid19 = "4000-0000-0000-0000-006";
        String invalidLuhn = "4111-1111-1111-1112";
        String tooShort12 = "411111111111";
        String tooLong20 = "41111111111111111111";

        String input =
                String.join(
                        " | ",
                        valid16,
                        valid13,
                        valid19,
                        invalidLuhn,
                        tooShort12,
                        tooLong20);
        RedactionResult result =
                Redactors.redactText(input, List.of(new Redactors.CreditCardRedactor()));

        assertEquals(3, result.totalRedactions());
        assertEquals(
                "[REDACTED_CARD] | [REDACTED_CARD] | [REDACTED_CARD] | 4111-1111-1111-1112 | 411111111111 | 41111111111111111111",
                result.sanitizedText());
    }

    @Test
    void validatesCnpjAndRejectsInvalidOrRepeatedDigits() {
        String validFormatted = "11.222.333/0001-81";
        String validZeroCheck = "00000000000604";
        String validSecondZeroCheck = "00000000002720";
        String invalidCheck = "11.222.333/0001-82";
        String invalidSecondCheck = "11.222.333/0001-80";
        String allZeros = "00.000.000/0000-00";
        String allOnes = "11111111111111";

        String input =
                String.join(
                        " ",
                        validFormatted,
                        validZeroCheck,
                        validSecondZeroCheck,
                        invalidCheck,
                        invalidSecondCheck,
                        allZeros,
                        allOnes);
        RedactionResult result = Redactors.redactText(input, List.of(new Redactors.CnpjRedactor()));

        assertEquals(3, result.totalRedactions());
        assertEquals(
                "[REDACTED_CNPJ] [REDACTED_CNPJ] [REDACTED_CNPJ] 11.222.333/0001-82 11.222.333/0001-80 00.000.000/0000-00 11111111111111",
                result.sanitizedText());
    }

    @Test
    void validatesCpfAndRejectsInvalidOrRepeatedDigits() {
        String validFormatted = "529.982.247-25";
        String validFirstZeroRem10 = "12345678909";
        String validSecondZeroRem10 = "12345678810";
        String invalidFirstCheck = "529.982.247-35";
        String invalidSecondCheck = "529.982.247-26";
        String allOnes = "111.111.111-11";

        String input =
                String.join(
                        " ",
                        validFormatted,
                        validFirstZeroRem10,
                        validSecondZeroRem10,
                        invalidFirstCheck,
                        invalidSecondCheck,
                        allOnes);
        RedactionResult result = Redactors.redactText(input, List.of(new Redactors.CpfRedactor()));

        assertEquals(3, result.totalRedactions());
        assertEquals(
                "[REDACTED_CPF] [REDACTED_CPF] [REDACTED_CPF] 529.982.247-35 529.982.247-26 111.111.111-11",
                result.sanitizedText());
    }

    @Test
    void redactsPhonesWithoutMatchingPricesDatesOrOverlongNumbers() {
        String input =
                "Call (11) 99999-1234 or +55 11 98765-4321 or +44 20 7946-0958 or 12 3456-7890. "
                        + "Price R$ 120,00 and date 21/12/2026 and "
                        + "+999 (123) 99999-999999 is too long and 12 345-6789 has 9 digits.";
        RedactionResult result = Redactors.redactText(input);

        assertEquals(Map.of("phone", 4), result.countsByKind());
        assertTrue(result.sanitizedText().contains("R$ 120,00"));
        assertTrue(result.sanitizedText().contains("21/12/2026"));
        assertTrue(result.sanitizedText().contains("12 345-6789"));
        assertFalse(result.sanitizedText().contains("99999-1234"));
    }

    @Test
    void phoneRedactorRejectsOver15DigitsDirectly() {
        Redactors.PhoneRedactor phone = new Redactors.PhoneRedactor();
        RedactionStep step = phone.redact("+123 (456) 78901-23456");
        assertEquals(0, step.count());
        assertEquals("+123 (456) 78901-23456", step.sanitizedText());
    }

    @Test
    void defaultOrderRedactsStructuredIdsBeforePhoneMatching() {
        String input = "CPF 529.982.247-25 CNPJ 11.222.333/0001-81 Phone (11) 98888-7777";
        RedactionResult result = Redactors.redactText(input);

        assertEquals(
                "CPF [REDACTED_CPF] CNPJ [REDACTED_CNPJ] Phone [REDACTED_PHONE]",
                result.sanitizedText());
        assertEquals(Map.of("cpf", 1, "cnpj", 1, "phone", 1), result.countsByKind());
    }

    @Test
    void redactionModelsEnforceInvariantsAndImmutability() {
        RedactionResult empty = RedactionResult.empty("hello");
        assertEquals(0, empty.totalRedactions());
        assertThrows(
                UnsupportedOperationException.class,
                () -> empty.countsByKind().put("x", 1));

        assertThrows(IllegalArgumentException.class, () -> new RedactionStep("ok", -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RedactionResult("ok", Map.of(" ", 1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RedactionResult("ok", Map.of("cpf", -1)));

        RedactionResult nullMap = new RedactionResult("ok", null);
        assertTrue(nullMap.countsByKind().isEmpty());
    }

    @Test
    void supportsNullRedactorListFallbackAndCustomRedactorAggregation() {
        RedactionResult defaultFallback = Redactors.redactText("a@b.com", null);
        assertEquals(Map.of("email", 1), defaultFallback.countsByKind());

        TextRedactor custom2 =
                new TextRedactor() {
                    @Override
                    public String name() {
                        return "custom";
                    }

                    @Override
                    public RedactionStep redact(String text) {
                        return new RedactionStep(text.replace("BAR", "[Y]"), 2);
                    }
                };
        TextRedactor customNamed =
                new TextRedactor() {
                    @Override
                    public String name() {
                        return "custom";
                    }

                    @Override
                    public RedactionStep redact(String text) {
                        return new RedactionStep(text.replace("FOO", "[X]"), 1);
                    }
                };

        RedactionResult merged = Redactors.redactText("FOO BAR", List.of(customNamed, custom2));
        assertEquals("[X] [Y]", merged.sanitizedText());
        assertEquals(Map.of("custom", 3), merged.countsByKind());
    }
}
