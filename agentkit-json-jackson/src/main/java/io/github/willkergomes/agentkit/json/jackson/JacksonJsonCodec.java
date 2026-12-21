package io.github.willkergomes.agentkit.json.jackson;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.willkergomes.agentkit.structured.ExtractionException;
import io.github.willkergomes.agentkit.structured.JsonCodec;
import java.util.Map;
import java.util.Objects;

/**
 * Jackson 2 {@link JsonCodec} implementation automatically discovered via {@link java.util.ServiceLoader}.
 */
public final class JacksonJsonCodec implements JsonCodec {

    private final ObjectMapper objectMapper;

    /**
     * Creates a {@link JacksonJsonCodec} with default Jackson 2 configuration suitable for {@link java.util.ServiceLoader}.
     */
    public JacksonJsonCodec() {
        this(defaultObjectMapper());
    }

    /**
     * Creates a {@link JacksonJsonCodec} backed by a caller-supplied {@link ObjectMapper}.
     */
    public JacksonJsonCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public ObjectMapper objectMapper() {
        return objectMapper;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> parseObject(String json) {
        Object value = parseValue(json);
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        String actual = value == null ? "null" : value.getClass().getSimpleName();
        throw new ExtractionException("Expected JSON object, got " + actual, json);
    }

    @Override
    public Object parseValue(String json) {
        if (json == null || json.isBlank()) {
            throw new ExtractionException("JSON input is null or blank", json);
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            throw new ExtractionException(
                    "Invalid JSON: " + e.getOriginalMessage(), json, e);
        }
    }

    @Override
    public String stringify(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize value as JSON", e);
        }
    }

    @Override
    public String stringifyPretty(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to pretty-serialize value as JSON", e);
        }
    }

    private static ObjectMapper defaultObjectMapper() {
        return new ObjectMapper()
                .enable(DeserializationFeature.USE_LONG_FOR_INTS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }
}
