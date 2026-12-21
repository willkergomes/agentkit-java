package io.github.willkergomes.agentkit.structured;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PipeTableAndNormalizersTest {

    @Test
    void pipeTableSerializesEmptyTitleEscapingNumbersAndTruncation() {
        assertEquals("(empty)", PipeTableSerializer.serialize(List.of()));
        assertEquals(
                "Items\n(empty)",
                PipeTableSerializer.serialize(
                        List.of(), PipeTableSerializer.Options.builder().title("Items").build()));

        Map<String, Object> row1 = new LinkedHashMap<>();
        row1.put("name", "a|b\nc\r\nd");
        row1.put("score", 12.3400);
        row1.put("negZero", -0.0);
        row1.put("active", true);
        row1.put("emptyCol", null);

        Map<String, Object> row2 = new LinkedHashMap<>();
        row2.put("name", "x");
        row2.put("score", new BigDecimal("5.0000"));
        row2.put("negZero", 0.12345f);
        row2.put("active", false);
        row2.put("emptyCol", "");

        Map<String, Object> row3 = new LinkedHashMap<>();
        row3.put("name", "z");
        row3.put("score", 9);

        PipeTableSerializer.Options opts =
                PipeTableSerializer.Options.builder()
                        .title("Summary")
                        .maxRows(2)
                        .omitEmptyColumns(true)
                        .nullRepr("-")
                        .build();

        String table = PipeTableSerializer.serialize(List.of(row1, row2, row3), opts);
        String expected =
                """
                Summary
                name|score|negZero|active
                a\\|b c d|12.34|0|true
                x|5|0.1235|false
                ... (1 more rows truncated)""";
        assertEquals(expected, table);

        String explicitCols =
                PipeTableSerializer.serialize(
                        List.of(Map.of("a", List.of(1, 2), "b", 10)), List.of("b", "a"));
        assertEquals("b|a\n10|[1,2]", explicitCols);

        assertThrows(
                IllegalArgumentException.class,
                () -> PipeTableSerializer.Options.builder().maxRows(-1).build());
    }

    @Test
    void normalizersAreImmutableAndHandleWildcardsNumbersDefaultsAndUnknownKeys() {
        List<String> origTags = new ArrayList<>(List.of("  t1  "));
        Map<String, Object> item1 = new LinkedHashMap<>();
        item1.put("arms", "  left  ");
        item1.put("qty", " 3 ");
        Map<String, Object> item2 = new LinkedHashMap<>();
        item2.put("arms", null);
        item2.put("qty", "not_int");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "  Hello  ");
        payload.put("tags", origTags);
        payload.put("price", " 19.50 ");
        payload.put("flag", true);
        payload.put("badNum", "10d");
        payload.put("empty", null);
        payload.put("extra", "drop_me");
        payload.put("items", new ArrayList<>(List.of(item1, item2)));

        Normalizer chain =
                Normalizers.chain(
                        Normalizers.stripStrings(true),
                        Normalizers.coerceListFields(List.of("tags", "items.*.arms")),
                        Normalizers.coerceNumericFields(
                                List.of("price", "flag", "badNum"), List.of("items.*.qty")),
                        Normalizers.applyDefaults(
                                Map.of("empty", "fallback", "status", "NEW"), true),
                        Normalizers.dropUnknownKeys(
                                Set.of("title", "tags", "price", "flag", "badNum", "empty", "status", "items")));

        Map<String, Object> result = chain.normalize(payload);

        // Input payload must not be mutated
        assertEquals("  Hello  ", payload.get("title"));
        assertEquals(List.of("  t1  "), payload.get("tags"));
        assertEquals("drop_me", payload.get("extra"));
        assertEquals("  left  ", item1.get("arms"));
        assertNotSame(payload, result);

        assertEquals("Hello", result.get("title"));
        assertEquals(List.of("t1"), result.get("tags"));
        assertEquals(19.5, result.get("price"));
        assertEquals(Boolean.TRUE, result.get("flag"));
        assertEquals("10d", result.get("badNum"));
        assertEquals("fallback", result.get("empty"));
        assertEquals("NEW", result.get("status"));
        assertTrue(!result.containsKey("extra"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> normalizedItems = (List<Map<String, Object>>) result.get("items");
        assertEquals(List.of("left"), normalizedItems.get(0).get("arms"));
        assertEquals(3L, normalizedItems.get(0).get("qty"));
        assertEquals(List.of(), normalizedItems.get(1).get("arms"));
        assertEquals("not_int", normalizedItems.get(1).get("qty"));
    }

    @Test
    void mergerSupportsDeepAndShallowMergeWhilePreservingProtectedKeys() {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("id", "base-id");
        base.put("meta", new LinkedHashMap<>(Map.of("owner", "alice", "v", 1)));

        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("id", "hijacked-id");
        delta.put("meta", Map.of("v", 2, "tag", "updated"));
        delta.put("note", "added");

        DefaultPayloadMerger deepMerger = new DefaultPayloadMerger(true);
        Map<String, Object> deepResult = deepMerger.merge(base, delta, Set.of("id"));

        assertEquals("base-id", deepResult.get("id"));
        assertEquals("added", deepResult.get("note"));
        assertEquals(Map.of("owner", "alice", "v", 2, "tag", "updated"), deepResult.get("meta"));
        assertEquals("base-id", base.get("id"));
        assertEquals(1, ((Map<?, ?>) base.get("meta")).get("v"));

        DefaultPayloadMerger shallowMerger = new DefaultPayloadMerger(false);
        Map<String, Object> shallowResult = shallowMerger.merge(base, delta, Set.of("id"));
        assertEquals("base-id", shallowResult.get("id"));
        assertEquals(Map.of("v", 2, "tag", "updated"), shallowResult.get("meta"));
    }
}
