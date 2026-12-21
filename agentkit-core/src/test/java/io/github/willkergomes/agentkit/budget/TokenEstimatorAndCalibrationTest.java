package io.github.willkergomes.agentkit.budget;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class TokenEstimatorAndCalibrationTest {

    private static final Instant T0 = Instant.parse("2026-06-01T12:00:00Z");

    private static AccountProfile paidProfile() {
        return AccountProfile.builder("p-paid", "openai", "acct-1", "gpt-5", Tier.PAID)
                .inputCostPer1m(2.0)
                .cachedInputCostPer1m(0.5)
                .outputCostPer1m(8.0)
                .thinkingCostPer1m(10.0)
                .supportsThinking(true)
                .supportsVision(true)
                .supportsVideo(true)
                .maxOutputTokens(4096)
                .build();
    }

    @Test
    void textCachePrefixAndThinkingBudgetEstimation() {
        DefaultTokenEstimator estimator = new DefaultTokenEstimator();
        AccountProfile profile = paidProfile();
        CallSpec spec =
                CallSpec.builder("summarize")
                        .systemText("12345678") // 8 chars
                        .promptText("123456789012") // 12 chars; combined 21 chars with '\n'
                        .cachePrefixChars(8)
                        .thinkingLevel(ThinkingLevel.HIGH)
                        .expectedOutputTokens(200)
                        .build();

        TokenEstimate est = estimator.estimate(spec, profile);

        assertEquals(2, est.cachedInputTokens()); // ceil(8 / 4.0)
        assertEquals(4, est.inputTokens()); // "\n123456789012" = 13 chars -> ceil(13/4.0) = 4
        assertEquals(2, est.rawCachedInputTokens());
        assertEquals(4, est.rawInputTokens());
        assertEquals(6, est.rawTotalInputTokens());
        assertEquals(200, est.outputTokensP50());
        assertEquals(320, est.outputTokensP90());
        assertEquals(4096, est.thinkingTokensP90());
        assertEquals(6 + 320 + 4096, est.worstCaseTotalTokens());
        assertEquals("heuristic_char4", est.estimationMethod());
        assertTrue(est.estimatedCostUsd() > 0.0);
    }

    @Test
    void mediaEstimationCoversImageTilesVideoAudioAndDocuments() {
        DefaultTokenEstimator estimator = new DefaultTokenEstimator();
        AccountProfile profile = paidProfile();

        MediaItem smallImg = MediaItem.image(384, 384);
        MediaItem tiledImg = MediaItem.image(1500, 1000); // ceil(1500/768)=2 * ceil(1000/768)=2 = 4 tiles -> 1032
        MediaItem video = MediaItem.video(10.0, 2.0); // 10 * 2 * 290 = 5800
        MediaItem audio = MediaItem.audio(5.0); // 5 * 32 = 160
        MediaItem doc = MediaItem.document(16_000L); // 16000 / 16 = 1000

        CallSpec spec =
                CallSpec.builder("multimodal")
                        .mediaItems(List.of(smallImg, tiledImg, video, audio, doc))
                        .build();

        TokenEstimate est = estimator.estimate(spec, profile);
        int expectedMedia = 258 + (4 * 258) + 5800 + 160 + 1000;
        assertEquals(expectedMedia, est.inputTokens());
        assertEquals(Modality.MULTIMODAL, spec.modality());
    }

    @Test
    void mediaItemEncodingAndSizeHelpers() {
        byte[] payload = "hello-world".getBytes(StandardCharsets.UTF_8);
        MediaItem fromBytes = MediaItem.builder(MediaKind.DOCUMENT).dataBytes(payload).build();
        assertEquals("aGVsbG8td29ybGQ=", fromBytes.toBase64());
        assertEquals(payload.length, fromBytes.encodedSizeBytes());
        assertArrayEquals(payload, fromBytes.dataBytes());

        MediaItem fromB64 = MediaItem.builder(MediaKind.AUDIO).inlineB64("YWJjZA==").build();
        assertEquals("YWJjZA==", fromB64.toBase64());
        assertEquals(4L, fromB64.encodedSizeBytes());

        MediaItem empty = MediaItem.builder(MediaKind.IMAGE).build();
        assertNull(empty.toBase64());
        assertEquals(0L, empty.encodedSizeBytes());
    }

    @Test
    void ewmaAntiDriftUsesRawTotalInputAndIgnoresZeroActualInput() {
        InMemoryQuotaLedger ledger =
                new InMemoryQuotaLedger(
                        Clock.fixed(T0, ZoneOffset.UTC),
                        HeaderMode.CONSERVATIVE,
                        0.2,
                        200,
                        Duration.ofSeconds(90));
        DefaultTokenEstimator estimator =
                DefaultTokenEstimator.builder().minCalibrationSamples(2).build();
        AccountProfile profile = paidProfile();
        CallSpec spec =
                CallSpec.builder("classify")
                        .promptText("1234567890123456") // 16 chars -> raw = 4
                        .thinkingLevel(ThinkingLevel.LOW)
                        .build();

        // Sample 1: raw=4, actual=8 => ratio = 2.0
        TokenEstimate est1 = estimator.estimate(spec, profile, null);
        assertEquals(4, est1.rawTotalInputTokens());
        ledger.recordCall(
                profile,
                spec,
                est1,
                ActualUsage.builder(8, 100, T0).thinkingTokens(50).costUsd(0.01).build(),
                null,
                null);

        // Sample 2: calibrated est has input=8, raw=4; actual=8 => ratio MUST STILL be 8/4 = 2.0 (NOT 8/8 = 1.0!)
        CalibrationStats cal1 =
                ledger.getCalibration("openai", "gpt-5", "classify", ThinkingLevel.LOW);
        assertEquals(2.0, cal1.inputRatioEwma(), 1e-9);

        TokenEstimate est2 =
                estimator.estimate(
                        spec,
                        profile,
                        new CalibrationStats(
                                "openai",
                                "gpt-5",
                                "classify",
                                ThinkingLevel.LOW,
                                2,
                                cal1.inputRatioEwma(),
                                100,
                                100,
                                50,
                                50));
        assertEquals(8, est2.inputTokens());
        assertEquals(4, est2.rawTotalInputTokens());
        assertEquals("heuristic_char4+ewma", est2.estimationMethod());

        ledger.recordCall(
                profile,
                spec,
                est2,
                ActualUsage.builder(8, 120, T0.plusSeconds(1)).thinkingTokens(60).build(),
                null,
                null);

        CalibrationStats cal2 =
                ledger.getCalibration("openai", "gpt-5", "classify", ThinkingLevel.LOW);
        assertEquals(2.0, cal2.inputRatioEwma(), 1e-9);

        // Sample 3: actualInput == 0 must be IGNORED for EWMA update
        ledger.recordCall(
                profile,
                spec,
                est2,
                ActualUsage.builder(0, 140, T0.plusSeconds(2)).build(),
                null,
                null);
        CalibrationStats cal3 =
                ledger.getCalibration("openai", "gpt-5", "classify", ThinkingLevel.LOW);
        assertEquals(3, cal3.sampleCount());
        assertEquals(2.0, cal3.inputRatioEwma(), 1e-9);
        assertEquals(120, cal3.outputTokensP50());
    }

    @Test
    void clampsOutputTokensToProfileMaxOutputAndValidatesBounds() {
        DefaultTokenEstimator estimator = new DefaultTokenEstimator();
        AccountProfile smallMax = paidProfile().toBuilder().maxOutputTokens(128).build();
        CallSpec spec = CallSpec.builder("gen").promptText("hello").expectedOutputTokens(500).build();

        TokenEstimate est = estimator.estimate(spec, smallMax);
        assertEquals(128, est.outputTokensP50());
        assertEquals(128, est.outputTokensP90());

        assertThrows(
                IllegalArgumentException.class,
                () -> paidProfile().toBuilder().safetyMargin(0.0).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> paidProfile().toBuilder().safetyMargin(1.5).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> paidProfile().toBuilder().contextWindow(0).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> paidProfile().toBuilder().maxOutputTokens(0).build());
    }

    @Test
    void quotaWindowsCalculateCalendarDayAndRollingWindows() {
        Instant now = Instant.parse("2026-06-15T02:30:00Z");
        AccountProfile saoPaulo =
                paidProfile().toBuilder()
                        .quotaResetTz(ZoneId.of("America/Sao_Paulo"))
                        .dailyWindowMode(DailyWindowMode.CALENDAR_DAY)
                        .build();
        // 2026-06-15T02:30Z is 2026-06-14 23:30-03:00 -> day start is 2026-06-14T03:00Z
        assertEquals(
                Instant.parse("2026-06-14T03:00:00Z"),
                QuotaWindows.dayStartUtc(saoPaulo, now));
        assertEquals(
                Instant.parse("2026-06-15T03:00:00Z"),
                QuotaWindows.nextDailyResetUtc(saoPaulo, now));
        assertEquals(
                Instant.parse("2026-06-01T03:00:00Z"),
                QuotaWindows.monthStartUtc(saoPaulo, now));

        AccountProfile rolling =
                paidProfile().toBuilder().dailyWindowMode(DailyWindowMode.ROLLING_24H).build();
        assertEquals(now.minus(Duration.ofHours(24)), QuotaWindows.dayStartUtc(rolling, now));
        assertEquals(now.plus(Duration.ofHours(24)), QuotaWindows.nextDailyResetUtc(rolling, now));
        assertNotEquals(saoPaulo.effectiveThinkingCostPer1m(), 0.0);
    }
}
