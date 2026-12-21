package io.github.willkergomes.agentkit.json.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.willkergomes.agentkit.structured.ExtractionException;
import io.github.willkergomes.agentkit.structured.JsonCodec;
import io.github.willkergomes.agentkit.structured.JsonCodecs;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JacksonJsonCodecTest {

    @Test
    void serviceLoaderDiscoversJacksonJsonCodec() {
        JsonCodec codec = JsonCodecs.defaultCodec();
        assertInstanceOf(JacksonJsonCodec.class, codec);
    }

    @Test
    void roundTripsObjectsArraysPrimitivesAndUnicode() {
        JacksonJsonCodec codec = new JacksonJsonCodec();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", "Alice \"A\"\nLine2");
        input.put("count", 42L);
        input.put("score", 3.5);
        input.put("active", true);
        input.put("empty", null);
        input.put("tags", List.of("x", "y"));
        input.put("nested", Map.of("emoji", "\uD83D\uDE00"));

        String json = codec.stringify(input);
        Map<String, Object> decoded = codec.parseObject(json);
        assertEquals(input, decoded);

        String pretty = codec.stringifyPretty(input);
        assertTrue(pretty.contains("\n"));
        assertEquals(input, codec.parseObject(pretty));
    }

    @Test
    void parseValueSupportsScalarsAndArrays() {
        JacksonJsonCodec codec = new JacksonJsonCodec();
        assertEquals(List.of(1L, "two", false), codec.parseValue("[1, \"two\", false]"));
        assertNull(codec.parseValue("null"));
        assertEquals("hello", codec.parseValue("\"hello\""));
    }

    @Test
    void rejectsNullBlankMalformedTrailingTokensAndNonObjects() {
        JacksonJsonCodec codec = new JacksonJsonCodec();
        assertThrows(ExtractionException.class, () -> codec.parseObject(null));
        assertThrows(ExtractionException.class, () -> codec.parseObject("   "));
        assertThrows(ExtractionException.class, () -> codec.parseObject("{bad"));
        assertThrows(ExtractionException.class, () -> codec.parseObject("{\"a\":1} trailing"));
        assertThrows(ExtractionException.class, () -> codec.parseObject("[1, 2, 3]"));
        assertThrows(ExtractionException.class, () -> codec.parseObject("null"));
    }

    @Test
    void supportsCustomObjectMapperAndRejectsUnserializableValues() {
        ObjectMapper customMapper = new ObjectMapper();
        JacksonJsonCodec codec = new JacksonJsonCodec(customMapper);
        assertSame(customMapper, codec.objectMapper());
        assertNotNull(codec.stringify(Map.of("ok", true)));

        Object unserializable = new Object();
        assertThrows(IllegalArgumentException.class, () -> codec.stringify(unserializable));
        assertThrows(IllegalArgumentException.class, () -> codec.stringifyPretty(unserializable));
    }
}
