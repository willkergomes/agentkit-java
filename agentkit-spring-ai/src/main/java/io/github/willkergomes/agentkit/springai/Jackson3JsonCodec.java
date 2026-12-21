package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.structured.ExtractionException;
import io.github.willkergomes.agentkit.structured.JsonCodec;
import java.util.Map;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Jackson 3 ({@code tools.jackson.*}) {@link JsonCodec} adapter for Spring Boot 4 applications
 * requiring zero Jackson 2 dependency.
 */
public final class Jackson3JsonCodec implements JsonCodec {

    private final JsonMapper jsonMapper;

    /**
     * Creates a codec backed by a default Jackson 3 {@link JsonMapper}.
     */
    public Jackson3JsonCodec() {
        this(defaultJsonMapper());
    }

    /**
     * Creates a codec delegating to the caller-supplied Jackson 3 {@link JsonMapper}.
     */
    public Jackson3JsonCodec(JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    public JsonMapper jsonMapper() {
        return jsonMapper;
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
            return jsonMapper.readValue(json, Object.class);
        } catch (JacksonException e) {
            throw new ExtractionException("Invalid JSON: " + e.getOriginalMessage(), json, e);
        }
    }

    @Override
    public String stringify(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Failed to serialize value as JSON", e);
        }
    }

    @Override
    public String stringifyPretty(Object value) {
        try {
            return jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Failed to pretty-serialize value as JSON", e);
        }
    }

    private static JsonMapper defaultJsonMapper() {
        return JsonMapper.builder()
                .enable(DeserializationFeature.USE_LONG_FOR_INTS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();
    }
}
