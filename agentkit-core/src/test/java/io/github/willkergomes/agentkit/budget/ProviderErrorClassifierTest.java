package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class ProviderErrorClassifierTest {

    @Test
    void classifiesAllEightErrorKindsAndPreservesStatusCode() {
        assertEquals(
                ErrorKind.NETWORK,
                ProviderErrorClassifier.classify(
                                new RuntimeException("outer", new IOException("connection reset")))
                        .kind());
        assertEquals(
                ErrorKind.NETWORK,
                ProviderErrorClassifier.classify(null, "request timed out", null).kind());
        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(402, "payment required", null).kind());
        assertEquals(
                ErrorKind.FATAL_QUOTA_DAILY,
                ProviderErrorClassifier.classify(429, "daily quota reached", null).kind());
        assertEquals(
                ErrorKind.TRANSIENT_RATE_LIMIT,
                ProviderErrorClassifier.classify(429, "Too many requests", null).kind());
        assertEquals(
                ErrorKind.AUTH_ERROR,
                ProviderErrorClassifier.classify(401, "unauthorized", null).kind());
        assertEquals(
                ErrorKind.AUTH_ERROR,
                ProviderErrorClassifier.classify(403, "forbidden", null).kind());
        assertEquals(
                ErrorKind.MODEL_NOT_FOUND,
                ProviderErrorClassifier.classify(404, "model not found", null).kind());
        assertEquals(
                ErrorKind.INVALID_REQUEST,
                ProviderErrorClassifier.classify(422, "unprocessable entity", null).kind());
        assertEquals(
                ErrorKind.PROVIDER_5XX,
                ProviderErrorClassifier.classify(503, "upstream down", null).kind());
    }

    @Test
    void disambiguatesHttp429IntoSpendCapDailyQuotaAndTransientRateLimit() {
        ProviderError spendCap =
                ProviderErrorClassifier.classify(429, "spending cap exceeded for org", null);
        assertEquals(ErrorKind.FATAL_SPEND_CAP, spendCap.kind());
        assertEquals(429, spendCap.statusCode());

        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(429, "Billing hard limit has been reached", null)
                        .kind());
        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(429, "monthly budget exhausted", null).kind());
        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(
                                429, "insufficient_quota: please check billing details", null)
                        .kind());
        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(
                                429, "insufficient_quota: budget limit reached", null)
                        .kind());
        assertEquals(
                ErrorKind.FATAL_SPEND_CAP,
                ProviderErrorClassifier.classify(
                                429, "insufficient_quota: You exceeded your current quota", null)
                        .kind());

        ProviderError dailyRpd =
                ProviderErrorClassifier.classify(429, "Exceeded quota metric RPD", null);
        assertEquals(ErrorKind.FATAL_QUOTA_DAILY, dailyRpd.kind());
        assertEquals(429, dailyRpd.statusCode());

        assertEquals(
                ErrorKind.FATAL_QUOTA_DAILY,
                ProviderErrorClassifier.classify(429, "requests per day limit hit", null).kind());
        assertEquals(
                ErrorKind.FATAL_QUOTA_DAILY,
                ProviderErrorClassifier.classify(429, "tokens per day exhausted", null).kind());
        assertEquals(
                ErrorKind.FATAL_QUOTA_DAILY,
                ProviderErrorClassifier.classify(
                                429, "GenerateRequestsPerDayPerProjectPerModel", null)
                        .kind());
        assertEquals(
                ErrorKind.FATAL_QUOTA_DAILY,
                ProviderErrorClassifier.classify(429, "insufficient_quota: TPD exceeded", null)
                        .kind());

        ProviderError transientRpm =
                ProviderErrorClassifier.classify(429, "Rate limit reached: RPM exceeded", null);
        assertEquals(ErrorKind.TRANSIENT_RATE_LIMIT, transientRpm.kind());
        assertEquals(429, transientRpm.statusCode());
    }

    @Test
    void avoidsFalsePositiveAuthMatchForAuthorAndHandlesNullsAndInference() {
        ProviderError authorError =
                ProviderErrorClassifier.classify(new RuntimeException("invalid author name"));
        assertEquals(ErrorKind.PROVIDER_5XX, authorError.kind());
        assertNull(authorError.statusCode());

        ProviderError authorBadReq =
                ProviderErrorClassifier.classify(400, "author field is required", null);
        assertEquals(ErrorKind.INVALID_REQUEST, authorBadReq.kind());

        assertEquals(
                ErrorKind.AUTH_ERROR,
                ProviderErrorClassifier.classify(null, "authentication failed", null).kind());
        assertEquals(
                ErrorKind.AUTH_ERROR,
                ProviderErrorClassifier.classify(null, "invalid api key provided", null).kind());

        ProviderError inferred402 =
                ProviderErrorClassifier.classify(null, "HTTP 402 spend cap", null);
        assertEquals(ErrorKind.FATAL_SPEND_CAP, inferred402.kind());
        assertEquals(402, inferred402.statusCode());

        ProviderError inferred422 =
                ProviderErrorClassifier.classify(null, "HTTP 422 bad payload", null);
        assertEquals(ErrorKind.INVALID_REQUEST, inferred422.kind());
        assertEquals(422, inferred422.statusCode());

        ProviderError empty = ProviderErrorClassifier.classify(null, null, null);
        assertEquals(ErrorKind.PROVIDER_5XX, empty.kind());
        assertEquals("Unknown provider error", empty.message());

        ProviderError statusOnly = ProviderErrorClassifier.classify(502, " ", null);
        assertEquals(ErrorKind.PROVIDER_5XX, statusOnly.kind());
        assertEquals("HTTP 502", statusOnly.message());

        assertThrows(NullPointerException.class, () -> ProviderErrorClassifier.classify(null));
    }
}
