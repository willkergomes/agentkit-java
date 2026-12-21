package io.github.willkergomes.agentkit.structured;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Zero-dependency RFC 8259 JSON parser and serializer for {@code agentkit-core}.
 */
public final class SimpleJsonCodec implements JsonCodec {

    public static final SimpleJsonCodec INSTANCE = new SimpleJsonCodec();
    private static final int MAX_DEPTH = 512;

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
        Parser parser = new Parser(json);
        parser.skipWhitespace();
        Object value = parser.parseValue(0);
        parser.skipWhitespace();
        if (parser.hasRemaining()) {
            throw new ExtractionException(
                    "Unexpected trailing characters at position " + parser.pos, json);
        }
        return value;
    }

    @Override
    public String stringify(Object value) {
        StringBuilder sb = new StringBuilder();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        writeValue(value, sb, false, 0, visited);
        return sb.toString();
    }

    @Override
    public String stringifyPretty(Object value) {
        StringBuilder sb = new StringBuilder();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        writeValue(value, sb, true, 0, visited);
        return sb.toString();
    }

    private static void writeValue(
            Object value, StringBuilder sb, boolean pretty, int depth, Set<Object> visited) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof Boolean b) {
            sb.append(b ? "true" : "false");
            return;
        }
        if (value instanceof Number num) {
            writeNumber(num, sb);
            return;
        }
        if (value instanceof CharSequence cs) {
            writeEscapedString(cs.toString(), sb);
            return;
        }
        if (value instanceof Enum<?> en) {
            writeEscapedString(en.name(), sb);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            enterContainer(map, visited);
            try {
                writeObject(map, sb, pretty, depth, visited);
            } finally {
                visited.remove(map);
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            enterContainer(iterable, visited);
            try {
                writeIterable(iterable, sb, pretty, depth, visited);
            } finally {
                visited.remove(iterable);
            }
            return;
        }
        if (value.getClass().isArray()) {
            enterContainer(value, visited);
            try {
                writeArray(value, sb, pretty, depth, visited);
            } finally {
                visited.remove(value);
            }
            return;
        }
        throw new IllegalArgumentException(
                "Unsupported JSON value type: " + value.getClass().getName());
    }

    private static void enterContainer(Object container, Set<Object> visited) {
        if (!visited.add(container)) {
            throw new IllegalArgumentException("Circular reference detected during JSON serialization");
        }
    }

    private static void writeNumber(Number num, StringBuilder sb) {
        if (num instanceof Double d && !Double.isFinite(d)) {
            throw new IllegalArgumentException("Non-finite double cannot be serialized to JSON: " + d);
        }
        if (num instanceof Float f && !Float.isFinite(f)) {
            throw new IllegalArgumentException("Non-finite float cannot be serialized to JSON: " + f);
        }
        sb.append(num);
    }

    private static void writeObject(
            Map<?, ?> map, StringBuilder sb, boolean pretty, int depth, Set<Object> visited) {
        if (map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("JSON object keys must not be null");
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            if (pretty) {
                sb.append('\n');
                appendIndent(sb, depth + 1);
            }
            writeEscapedString(String.valueOf(entry.getKey()), sb);
            sb.append(pretty ? ": " : ":");
            writeValue(entry.getValue(), sb, pretty, depth + 1, visited);
        }
        if (pretty) {
            sb.append('\n');
            appendIndent(sb, depth);
        }
        sb.append('}');
    }

    private static void writeIterable(
            Iterable<?> iterable, StringBuilder sb, boolean pretty, int depth, Set<Object> visited) {
        var it = iterable.iterator();
        if (!it.hasNext()) {
            sb.append("[]");
            return;
        }
        sb.append('[');
        boolean first = true;
        while (it.hasNext()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            if (pretty) {
                sb.append('\n');
                appendIndent(sb, depth + 1);
            }
            writeValue(it.next(), sb, pretty, depth + 1, visited);
        }
        if (pretty) {
            sb.append('\n');
            appendIndent(sb, depth);
        }
        sb.append(']');
    }

    private static void writeArray(
            Object array, StringBuilder sb, boolean pretty, int depth, Set<Object> visited) {
        int len = Array.getLength(array);
        if (len == 0) {
            sb.append("[]");
            return;
        }
        sb.append('[');
        for (int i = 0; i < len; i++) {
            if (i > 0) {
                sb.append(',');
            }
            if (pretty) {
                sb.append('\n');
                appendIndent(sb, depth + 1);
            }
            writeValue(Array.get(array, i), sb, pretty, depth + 1, visited);
        }
        if (pretty) {
            sb.append('\n');
            appendIndent(sb, depth);
        }
        sb.append(']');
    }

    private static void appendIndent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) {
            sb.append("  ");
        }
    }

    private static void writeEscapedString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    private static final class Parser {
        private final String src;
        private final int len;
        private int pos;

        Parser(String src) {
            this.src = src;
            this.len = src.length();
        }

        boolean hasRemaining() {
            return pos < len;
        }

        void skipWhitespace() {
            while (pos < len) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        Object parseValue(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("Maximum JSON nesting depth exceeded");
            }
            if (pos >= len) {
                throw error("Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject(depth + 1);
                case '[' -> parseArray(depth + 1);
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw error("Unexpected character '" + c + "' at position " + pos);
                }
            };
        }

        private Map<String, Object> parseObject(int depth) {
            pos++; // consume '{'
            skipWhitespace();
            Map<String, Object> map = new LinkedHashMap<>();
            if (pos < len && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (pos >= len || src.charAt(pos) != '"') {
                    throw error("Expected object key string at position " + pos);
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                Object value = parseValue(depth);
                map.put(key, value);
                skipWhitespace();
                if (pos >= len) {
                    throw error("Unterminated JSON object");
                }
                char next = src.charAt(pos++);
                if (next == '}') {
                    return map;
                }
                if (next != ',') {
                    throw error("Expected ',' or '}' in object at position " + (pos - 1));
                }
            }
        }

        private List<Object> parseArray(int depth) {
            pos++; // consume '['
            skipWhitespace();
            List<Object> list = new ArrayList<>();
            if (pos < len && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                skipWhitespace();
                list.add(parseValue(depth));
                skipWhitespace();
                if (pos >= len) {
                    throw error("Unterminated JSON array");
                }
                char next = src.charAt(pos++);
                if (next == ']') {
                    return list;
                }
                if (next != ',') {
                    throw error("Expected ',' or ']' in array at position " + (pos - 1));
                }
            }
        }

        private String parseString() {
            pos++; // consume opening '"'
            StringBuilder sb = new StringBuilder();
            while (pos < len) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw error("Unescaped control character in string at position " + (pos - 1));
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (pos >= len) {
                    throw error("Unterminated escape sequence in string");
                }
                char esc = src.charAt(pos++);
                switch (esc) {
                    case '"', '\\', '/' -> sb.append(esc);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> sb.append(parseUnicodeEscape());
                    default -> throw error("Invalid escape sequence '\\" + esc + "'");
                }
            }
            throw error("Unterminated JSON string");
        }

        private char parseUnicodeEscape() {
            if (pos + 4 > len) {
                throw error("Incomplete \\uXXXX escape at position " + pos);
            }
            int codeUnit = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(src.charAt(pos++), 16);
                if (digit < 0) {
                    throw error("Invalid hex digit in \\uXXXX escape at position " + (pos - 1));
                }
                codeUnit = (codeUnit << 4) | digit;
            }
            return (char) codeUnit;
        }

        private Number parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
                if (pos >= len) {
                    throw error("Invalid number after '-' at position " + start);
                }
            }
            if (src.charAt(pos) == '0') {
                pos++;
                if (pos < len && Character.isDigit(src.charAt(pos))) {
                    throw error("Leading zero in number at position " + start);
                }
            } else if (src.charAt(pos) >= '1' && src.charAt(pos) <= '9') {
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            } else {
                throw error("Invalid number at position " + start);
            }

            boolean isFloat = false;
            if (pos < len && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                if (pos >= len || !Character.isDigit(src.charAt(pos))) {
                    throw error("Expected digit after decimal point at position " + pos);
                }
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < len && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < len && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= len || !Character.isDigit(src.charAt(pos))) {
                    throw error("Expected digit in exponent at position " + pos);
                }
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }

            String token = src.substring(start, pos);
            try {
                if (!isFloat) {
                    return Long.parseLong(token);
                }
                double d = Double.parseDouble(token);
                if (!Double.isFinite(d)) {
                    throw error("Number out of finite double range: " + token);
                }
                return d;
            } catch (NumberFormatException e) {
                if (!isFloat) {
                    double d = Double.parseDouble(token);
                    if (Double.isFinite(d)) {
                        return d;
                    }
                }
                throw error("Invalid number: " + token);
            }
        }

        private Object parseLiteral(String expected, Object result) {
            if (!src.startsWith(expected, pos)) {
                throw error("Invalid literal at position " + pos);
            }
            pos += expected.length();
            return result;
        }

        private void expect(char expected) {
            if (pos >= len || src.charAt(pos) != expected) {
                throw error("Expected '" + expected + "' at position " + pos);
            }
            pos++;
        }

        private ExtractionException error(String reason) {
            return new ExtractionException(reason, src);
        }
    }
}
