package io.github.willkergomes.agentkit.structured;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SimpleJsonCodecAndExtractorTest {

    private final SimpleJsonCodec codec = SimpleJsonCodec.INSTANCE;

    private enum SampleEnum {
        ALPHA
    }

    @Test
    void parsesAndStringifiesRfc8259TypesAndEscapes() {
        String json =
                """
                \t{
                  "emptyObj": {},
                  "emptyArr": [],
                  "text": "quote:\\" backslash:\\\\ slash:\\/ ctrl:\\b\\f\\n\\r\\t",
                  "unicode": "\\u0041\\u00e9\\uD83D\\uDE00",
                  "intVal": -42,
                  "zero": 0,
                  "floatVal": -12.5e+2,
                  "boolTrue": true,
                  "boolFalse": false,
                  "nil": null,
                  "nested": [{"k": [1, 2.5, "x"]}]
                }\r\n""";

        Map<String, Object> parsed = codec.parseObject(json);
        assertEquals(Map.of(), parsed.get("emptyObj"));
        assertEquals(List.of(), parsed.get("emptyArr"));
        assertEquals("quote:\" backslash:\\ slash:/ ctrl:\b\f\n\r\t", parsed.get("text"));
        assertEquals("Aé\uD83D\uDE00", parsed.get("unicode"));
        assertEquals(-42L, parsed.get("intVal"));
        assertEquals(0L, parsed.get("zero"));
        assertEquals(-1250.0, parsed.get("floatVal"));
        assertEquals(Boolean.TRUE, parsed.get("boolTrue"));
        assertEquals(Boolean.FALSE, parsed.get("boolFalse"));
        assertNull(parsed.get("nil"));

        String compact = codec.stringify(parsed);
        assertEquals(parsed, codec.parseObject(compact));

        String pretty = codec.stringifyPretty(parsed);
        assertTrue(pretty.contains("\n  \"text\": "));
        assertEquals(parsed, codec.parseObject(pretty));
    }

    @Test
    void stringifiesArraysEnumsControlCharsAndRejectsCyclesAndUnsupportedTypes() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("arr", new int[] {1, 2});
        payload.put("emptyArr", new Object[] {});
        payload.put("enumVal", SampleEnum.ALPHA);
        payload.put("ctrl", "\u0001");

        String json = codec.stringifyPretty(payload);
        Map<String, Object> reparsed = codec.parseObject(json);
        assertEquals(List.of(1L, 2L), reparsed.get("arr"));
        assertEquals(List.of(), reparsed.get("emptyArr"));
        assertEquals("ALPHA", reparsed.get("enumVal"));
        assertEquals("\u0001", reparsed.get("ctrl"));

        Map<String, Object> cyclic = new LinkedHashMap<>();
        cyclic.put("self", cyclic);
        assertThrows(IllegalArgumentException.class, () -> codec.stringify(cyclic));

        List<Object> cyclicList = new ArrayList<>();
        cyclicList.add(cyclicList);
        assertThrows(IllegalArgumentException.class, () -> codec.stringify(cyclicList));

        assertThrows(IllegalArgumentException.class, () -> codec.stringify(Double.NaN));
        assertThrows(
                IllegalArgumentException.class, () -> codec.stringify(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> codec.stringify(new Object()));

        Map<Object, Object> nullKeyMap = new LinkedHashMap<>();
        nullKeyMap.put(null, "x");
        assertThrows(IllegalArgumentException.class, () -> codec.stringify(nullKeyMap));
    }

    @Test
    void rejectsMalformedJsonAndCapsExtractionExcerpt() {
        List<String> malformedInputs =
                List.of(
                        "",
                        "   ",
                        "{",
                        "{\"a\" 1}",
                        "{\"a\":1,}",
                        "{1:2}",
                        "[1,]",
                        "[1 2]",
                        "\"unterminated",
                        "\"bad\\xescape\"",
                        "\"bad\\u12\"",
                        "\"bad\\u123z\"",
                        "\"\n\"",
                        "01",
                        "-",
                        "1.",
                        "1e",
                        "1e+",
                        "tru",
                        "{\"a\":1} extra",
                        "[1,2]");

        for (String bad : malformedInputs) {
            assertThrows(
                    ExtractionException.class,
                    () -> codec.parseObject(bad),
                    "Expected ExtractionException for: " + bad);
        }
        assertThrows(ExtractionException.class, () -> codec.parseObject(null));
        assertThrows(ExtractionException.class, () -> codec.parseValue("99999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999"));

        String huge = "x".repeat(1_000);
        ExtractionException ex = assertThrows(ExtractionException.class, () -> codec.parseObject(huge));
        assertEquals(ExtractionException.MAX_RAW_EXCERPT_CHARS, ex.rawExcerpt().length());
        assertTrue(ex.reason().contains("Unexpected"));
    }

    @Test
    void jsonCodecsFallsBackToSimpleWhenNoServiceProviderVisible() {
        ClassLoader emptyLoader = new URLClassLoader(new URL[0], null);
        assertSame(SimpleJsonCodec.INSTANCE, JsonCodecs.defaultCodec(emptyLoader));
        assertSame(SimpleJsonCodec.INSTANCE, JsonCodecs.simple());
        assertInstanceOf(SimpleJsonCodec.class, JsonCodecs.defaultCodec());
        assertSame(JsonCodecs.defaultCodec(), JsonCodecs.defaultCodec());
    }

    @Test
    void extractorHandlesBomThinkingBlocksFencesAndProseWithStringBraces() {
        String raw =
                "\uFEFF<think>reasoning {not json} </think>\n"
                        + "Here is your result:\n"
                        + "```json\n"
                        + "{\"msg\": \"hello } { \\\"world\\\"\", \"n\": 7}\n"
                        + "```\n"
                        + "<think>unclosed thinking at EOF";

        Map<String, Object> extracted = JsonExtractor.extractJson(raw);
        assertEquals("hello } { \"world\"", extracted.get("msg"));
        assertEquals(7L, extracted.get("n"));

        String proseWithNoiseBraces =
                "Note {ignore me} then {\"ok\": true, \"text\": \"a { b } \\\"c\\\"\"} done.";
        Map<String, Object> fromProse = JsonExtractor.extractJson(proseWithNoiseBraces, codec);
        assertEquals(Boolean.TRUE, fromProse.get("ok"));
        assertEquals("a { b } \"c\"", fromProse.get("text"));

        assertEquals(
                "hello",
                JsonExtractor.stripThinkingBlocks("<think>a</think>hello<think>b"));
        assertEquals("", JsonExtractor.stripThinkingBlocks(null));
    }

    @Test
    void extractorSupportsNonObjectModeAndRejectsNonObjectWhenExpected() {
        Object arrayResult = JsonExtractor.extractJson("Result: [1, 2, 3]", false);
        assertEquals(List.of(1L, 2L, 3L), arrayResult);

        assertNull(JsonExtractor.extractJson("null", false, true, codec));

        ExtractionException nonObjectEx =
                assertThrows(
                        ExtractionException.class,
                        () -> JsonExtractor.extractJson("[1, 2, 3]", true, true, codec));
        assertTrue(nonObjectEx.reason().contains("Expected JSON object"));

        assertThrows(
                ExtractionException.class,
                () -> JsonExtractor.extractJson("<think>only thinking", true, true, codec));
        assertThrows(
                ExtractionException.class,
                () -> JsonExtractor.extractJson("```\n```", true, true, codec));
        assertThrows(
                ExtractionException.class, () -> JsonExtractor.extractJson(null, true, true, codec));
    }
}
