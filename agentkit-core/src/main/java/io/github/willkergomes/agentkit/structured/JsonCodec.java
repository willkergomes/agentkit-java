package io.github.willkergomes.agentkit.structured;

import java.util.Map;

/**
 * Service provider interface for JSON parsing and serialization without forcing a specific library on {@code agentkit-core}.
 */
public interface JsonCodec {

    /**
     * Parses a JSON object into a map preserving key order where supported.
     *
     * @throws ExtractionException or {@link IllegalArgumentException} if input is malformed or not a JSON object
     */
    Map<String, Object> parseObject(String json);

    /**
     * Parses any valid JSON value (object, array, string, number, boolean, or {@code null}).
     *
     * @throws ExtractionException or {@link IllegalArgumentException} if input is malformed
     */
    Object parseValue(String json);

    /**
     * Serializes a Java value into compact JSON.
     */
    String stringify(Object value);

    /**
     * Serializes a Java value into human-readable formatted JSON.
     */
    default String stringifyPretty(Object value) {
        return stringify(value);
    }
}
