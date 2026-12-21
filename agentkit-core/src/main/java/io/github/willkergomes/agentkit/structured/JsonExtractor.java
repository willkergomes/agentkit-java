package io.github.willkergomes.agentkit.structured;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resilient zero-token JSON extractor handling BOMs, {@code <think>} blocks, markdown fences, and prose wrappers.
 */
public final class JsonExtractor {

    private static final Pattern CLOSED_THINK =
            Pattern.compile("(?is)<think\\b[^>]*>.*?</think>");
    private static final Pattern UNCLOSED_THINK = Pattern.compile("(?is)<think\\b[^>]*>.*$");
    private static final Pattern FULL_FENCE =
            Pattern.compile("(?is)\\A```[a-zA-Z0-9_-]*\\s*\\R?(.*?)\\s*```\\z");
    private static final Pattern EMBEDDED_FENCE =
            Pattern.compile("(?is)```[a-zA-Z0-9_-]*\\s*\\R?(.*?)```");

    private JsonExtractor() {}

    /**
     * Strips closed {@code <think>...</think>} blocks and any trailing unclosed {@code <think>...} block to EOF.
     */
    public static String stripThinkingBlocks(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String withoutClosed = CLOSED_THINK.matcher(text).replaceAll("");
        return UNCLOSED_THINK.matcher(withoutClosed).replaceAll("").trim();
    }

    /**
     * Extracts a JSON object from raw model text using {@link JsonCodecs#defaultCodec()} and thinking stripping enabled.
     */
    public static Map<String, Object> extractJson(String rawText) {
        return extractObject(rawText, true, JsonCodecs.defaultCodec());
    }

    /**
     * Extracts a JSON object from raw model text using the supplied {@link JsonCodec}.
     */
    public static Map<String, Object> extractJson(String rawText, JsonCodec codec) {
        return extractObject(rawText, true, codec);
    }

    /**
     * Extracts a JSON value or object from raw model text using {@link JsonCodecs#defaultCodec()}.
     */
    public static Object extractJson(String rawText, boolean expectObject) {
        return extractJson(rawText, expectObject, true, JsonCodecs.defaultCodec());
    }

    /**
     * Extracts a JSON value or object from raw model text using {@link JsonCodecs#defaultCodec()}.
     */
    public static Object extractJson(
            String rawText, boolean expectObject, boolean stripThinking) {
        return extractJson(rawText, expectObject, stripThinking, JsonCodecs.defaultCodec());
    }

    /**
     * Extracts a JSON object from raw model text.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> extractObject(
            String rawText, boolean stripThinking, JsonCodec codec) {
        return (Map<String, Object>) extractJson(rawText, true, stripThinking, codec);
    }

    /**
     * Extracts JSON from raw model output:
     * strips BOM and optional {@code <think>} blocks, unwraps markdown code fences, attempts a fast-path parse,
     * and falls back to balanced {@code {...}} / {@code [...]} scanning ignoring braces inside strings.
     */
    public static Object extractJson(
            String rawText, boolean expectObject, boolean stripThinking, JsonCodec codec) {
        Objects.requireNonNull(codec, "codec must not be null");
        if (rawText == null) {
            throw new ExtractionException("Raw model output is null", "");
        }
        String cleaned = stripBom(rawText).trim();
        if (stripThinking) {
            cleaned = stripThinkingBlocks(cleaned);
        }
        if (cleaned.isEmpty()) {
            throw new ExtractionException("Model output is empty after preprocessing", rawText);
        }

        String candidate = unwrapFence(cleaned);
        if (candidate.isEmpty()) {
            throw new ExtractionException("Fenced JSON block is empty", rawText);
        }

        // Fast path: direct decode of cleaned or unwrapped candidate
        Object direct = tryParse(candidate, expectObject, codec);
        if (direct != null) {
            return direct;
        }
        if (!expectObject && "null".equals(candidate)) {
            return null;
        }

        // Check embedded markdown fences before falling back to raw prose scan
        Matcher embedded = EMBEDDED_FENCE.matcher(cleaned);
        while (embedded.find()) {
            String inner = embedded.group(1).trim();
            if (!inner.isEmpty()) {
                Object parsedFence = tryParse(inner, expectObject, codec);
                if (parsedFence != null) {
                    return parsedFence;
                }
            }
        }

        // Fallback scan for balanced JSON object or array
        Object scanned = scanBalancedJson(cleaned, expectObject, codec);
        if (scanned != null) {
            return scanned;
        }

        // Distinguish non-object JSON when expectObject=true
        if (expectObject) {
            Object any = tryParse(candidate, false, codec);
            if (any != null) {
                throw new ExtractionException(
                        "Expected JSON object, got " + any.getClass().getSimpleName(), rawText);
            }
            Object anyScanned = scanBalancedJson(cleaned, false, codec);
            if (anyScanned != null) {
                throw new ExtractionException(
                        "Expected JSON object, got " + anyScanned.getClass().getSimpleName(),
                        rawText);
            }
        }

        throw new ExtractionException(
                expectObject ? "No valid JSON object found in text" : "No valid JSON found in text",
                rawText);
    }

    private static String stripBom(String text) {
        int idx = 0;
        while (idx < text.length() && text.charAt(idx) == '\uFEFF') {
            idx++;
        }
        return idx == 0 ? text : text.substring(idx);
    }

    private static String unwrapFence(String text) {
        Matcher matcher = FULL_FENCE.matcher(text);
        if (matcher.matches()) {
            return matcher.group(1).trim();
        }
        return text;
    }

    private static Object tryParse(String candidate, boolean expectObject, JsonCodec codec) {
        try {
            if (expectObject) {
                return codec.parseObject(candidate);
            }
            return codec.parseValue(candidate);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Object scanBalancedJson(String text, boolean expectObject, JsonCodec codec) {
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char open = text.charAt(i);
            if (open != '{' && (expectObject || open != '[')) {
                continue;
            }
            int end = findBalancedEnd(text, i);
            if (end > i) {
                String slice = text.substring(i, end + 1);
                Object parsed = tryParse(slice, expectObject, codec);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return null;
    }

    private static int findBalancedEnd(String text, int start) {
        char open = text.charAt(start);
        char close = open == '{' ? '}' : ']';
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
}
