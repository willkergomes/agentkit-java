package io.github.willkergomes.agentkit.structured;

import java.util.Objects;

/**
 * Runtime exception raised when JSON extraction or parsing fails, retaining a bounded raw excerpt.
 */
public class ExtractionException extends RuntimeException {

    public static final int MAX_RAW_EXCERPT_CHARS = 500;

    private final String reason;
    private final String rawExcerpt;

    public ExtractionException(String reason) {
        this(reason, "", null);
    }

    public ExtractionException(String reason, String rawExcerpt) {
        this(reason, rawExcerpt, null);
    }

    public ExtractionException(String reason, String rawExcerpt, Throwable cause) {
        super(formatMessage(reason, capExcerpt(rawExcerpt)), cause);
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.rawExcerpt = capExcerpt(rawExcerpt);
    }

    /**
     * Returns the deterministic failure reason.
     */
    public String reason() {
        return reason;
    }

    /**
     * Returns the raw input excerpt capped at {@value #MAX_RAW_EXCERPT_CHARS} characters.
     */
    public String rawExcerpt() {
        return rawExcerpt;
    }

    private static String capExcerpt(String rawExcerpt) {
        if (rawExcerpt == null || rawExcerpt.isEmpty()) {
            return "";
        }
        return rawExcerpt.length() <= MAX_RAW_EXCERPT_CHARS
                ? rawExcerpt
                : rawExcerpt.substring(0, MAX_RAW_EXCERPT_CHARS);
    }

    private static String formatMessage(String reason, String cappedExcerpt) {
        Objects.requireNonNull(reason, "reason must not be null");
        if (cappedExcerpt.isEmpty()) {
            return reason;
        }
        return reason + " (excerpt: " + cappedExcerpt + ")";
    }
}
