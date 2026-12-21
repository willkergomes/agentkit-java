package io.github.willkergomes.agentkit.budget;

import java.io.IOException;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canonical, zero-dependency classifier mapping HTTP status codes, provider error messages,
 * and transport exceptions into {@link ProviderError} across all {@link ErrorKind} values.
 */
public final class ProviderErrorClassifier {

    private static final int MAX_CAUSE_DEPTH = 64;

    private static final Pattern DAILY_ABBREV_PATTERN = Pattern.compile("\\b(?:rpd|tpd)\\b");
    private static final Pattern AUTHENTICATION_PATTERN = Pattern.compile("\\bauthentication\\b");
    private static final Pattern STATUS_402_PATTERN = Pattern.compile("\\b402\\b");
    private static final Pattern STATUS_429_PATTERN = Pattern.compile("\\b429\\b");
    private static final Pattern STATUS_401_PATTERN = Pattern.compile("\\b401\\b");
    private static final Pattern STATUS_403_PATTERN = Pattern.compile("\\b403\\b");
    private static final Pattern STATUS_404_PATTERN = Pattern.compile("\\b404\\b");
    private static final Pattern STATUS_400_PATTERN = Pattern.compile("\\b400\\b");
    private static final Pattern HTTP_4XX_PATTERN = Pattern.compile("\\bhttp\\s+(4\\d{2})\\b");

    private ProviderErrorClassifier() {}

    /**
     * Classifies a {@link Throwable} without an explicit HTTP status code.
     */
    public static ProviderError classify(Throwable error) {
        Objects.requireNonNull(error, "error must not be null");
        return classify(null, error.getMessage(), error);
    }

    /**
     * Classifies an optional HTTP status code, error message, and optional {@link Throwable} cause
     * into a canonical {@link ProviderError}.
     */
    public static ProviderError classify(Integer statusCode, String message, Throwable cause) {
        String displayMessage = resolveDisplayMessage(statusCode, message, cause);
        String lower = buildMatchText(displayMessage, cause);
        Integer effectiveStatus = statusCode != null ? statusCode : inferStatusCode(lower);

        ErrorKind kind = resolveKind(statusCode, lower, cause);
        return ProviderError.builder(kind, displayMessage).statusCode(effectiveStatus).build();
    }

    private static ErrorKind resolveKind(Integer statusCode, String lower, Throwable cause) {
        if (hasCause(cause, IOException.class)) {
            return ErrorKind.NETWORK;
        }
        if (isSpendCap(statusCode, lower)) {
            return ErrorKind.FATAL_SPEND_CAP;
        }
        if (isDailyQuota(lower)) {
            return ErrorKind.FATAL_QUOTA_DAILY;
        }
        if (isRateLimit(statusCode, lower)) {
            return ErrorKind.TRANSIENT_RATE_LIMIT;
        }
        if (isAuthError(statusCode, lower)) {
            return ErrorKind.AUTH_ERROR;
        }
        if (isModelNotFound(statusCode, lower)) {
            return ErrorKind.MODEL_NOT_FOUND;
        }
        if (isInvalidRequest(statusCode, lower)) {
            return ErrorKind.INVALID_REQUEST;
        }
        if (isNetworkTimeout(lower)) {
            return ErrorKind.NETWORK;
        }
        return ErrorKind.PROVIDER_5XX;
    }

    private static boolean isSpendCap(Integer statusCode, String lower) {
        if (statusCode != null && statusCode == 402) {
            return true;
        }
        if (STATUS_402_PATTERN.matcher(lower).find()
                || lower.contains("spend cap")
                || lower.contains("spend_cap")
                || lower.contains("spending cap")
                || lower.contains("billing hard limit")
                || lower.contains("monthly budget")) {
            return true;
        }
        return lower.contains("insufficient_quota")
                && (lower.contains("billing")
                        || lower.contains("budget")
                        || lower.contains("exceeded your current quota"));
    }

    private static boolean isDailyQuota(String lower) {
        return lower.contains("daily quota")
                || lower.contains("requests per day")
                || lower.contains("tokens per day")
                || lower.contains("generaterequestsperday")
                || lower.contains("perday")
                || DAILY_ABBREV_PATTERN.matcher(lower).find();
    }

    private static boolean isRateLimit(Integer statusCode, String lower) {
        return (statusCode != null && statusCode == 429)
                || STATUS_429_PATTERN.matcher(lower).find()
                || lower.contains("rate limit")
                || lower.contains("ratelimit")
                || lower.contains("too many requests");
    }

    private static boolean isAuthError(Integer statusCode, String lower) {
        return (statusCode != null && (statusCode == 401 || statusCode == 403))
                || STATUS_401_PATTERN.matcher(lower).find()
                || STATUS_403_PATTERN.matcher(lower).find()
                || lower.contains("unauthorized")
                || lower.contains("forbidden")
                || lower.contains("invalid api key")
                || AUTHENTICATION_PATTERN.matcher(lower).find();
    }

    private static boolean isModelNotFound(Integer statusCode, String lower) {
        return (statusCode != null && statusCode == 404)
                || STATUS_404_PATTERN.matcher(lower).find()
                || lower.contains("model not found")
                || lower.contains("modelnotfound");
    }

    private static boolean isInvalidRequest(Integer statusCode, String lower) {
        return (statusCode != null && statusCode >= 400 && statusCode < 500)
                || STATUS_400_PATTERN.matcher(lower).find()
                || HTTP_4XX_PATTERN.matcher(lower).find()
                || lower.contains("invalid request")
                || lower.contains("invalidrequest")
                || lower.contains("bad request");
    }

    private static boolean isNetworkTimeout(String lower) {
        return lower.contains("timeout") || lower.contains("timed out");
    }

    private static Integer inferStatusCode(String lower) {
        if (STATUS_402_PATTERN.matcher(lower).find()) {
            return 402;
        }
        if (STATUS_429_PATTERN.matcher(lower).find()) {
            return 429;
        }
        if (STATUS_401_PATTERN.matcher(lower).find()) {
            return 401;
        }
        if (STATUS_403_PATTERN.matcher(lower).find()) {
            return 403;
        }
        if (STATUS_404_PATTERN.matcher(lower).find()) {
            return 404;
        }
        if (STATUS_400_PATTERN.matcher(lower).find()) {
            return 400;
        }
        Matcher matcher = HTTP_4XX_PATTERN.matcher(lower);
        if (matcher.find()) {
            return Integer.parseInt(matcher.group(1));
        }
        return null;
    }

    private static String resolveDisplayMessage(
            Integer statusCode, String message, Throwable cause) {
        if (message != null && !message.isBlank()) {
            return message;
        }
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        if (cause != null) {
            return cause.getClass().getSimpleName();
        }
        if (statusCode != null) {
            return "HTTP " + statusCode;
        }
        return "Unknown provider error";
    }

    private static String buildMatchText(String displayMessage, Throwable cause) {
        StringBuilder sb = new StringBuilder();
        if (cause != null) {
            sb.append(cause.getClass().getSimpleName()).append(' ');
        }
        sb.append(displayMessage);
        if (cause != null
                && cause.getMessage() != null
                && !cause.getMessage().isBlank()
                && !displayMessage.equals(cause.getMessage())) {
            sb.append(' ').append(cause.getMessage());
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable cursor = error;
        int depth = 0;
        while (cursor != null && depth++ < MAX_CAUSE_DEPTH) {
            if (type.isInstance(cursor)) {
                return true;
            }
            Throwable next = cursor.getCause();
            if (next == cursor) {
                break;
            }
            cursor = next;
        }
        return false;
    }
}
