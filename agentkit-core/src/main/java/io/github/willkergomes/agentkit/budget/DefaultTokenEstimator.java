package io.github.willkergomes.agentkit.budget;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Zero-dependency character-heuristic, multimodal, cache-prefix, and EWMA-calibrated {@link TokenEstimator}.
 */
public final class DefaultTokenEstimator implements TokenEstimator {

    public static final double DEFAULT_CHARS_PER_TOKEN = 4.0;
    public static final int DEFAULT_OUTPUT_P50 = 512;
    public static final double DEFAULT_OUTPUT_P90_MULTIPLIER = 1.6;
    public static final int DEFAULT_MIN_CALIBRATION_SAMPLES = 5;
    public static final double DEFAULT_MIN_RATIO_CLAMP = 0.5;
    public static final double DEFAULT_MAX_RATIO_CLAMP = 4.0;
    public static final int DEFAULT_IMAGE_BASE_TOKENS = 258;
    public static final double DEFAULT_VIDEO_TOKENS_PER_SEC = 290.0;
    public static final double DEFAULT_AUDIO_TOKENS_PER_SEC = 32.0;
    public static final int DEFAULT_DOCUMENT_TOKENS = 512;

    private static final Map<ThinkingLevel, Integer> DEFAULT_THINKING_BUDGETS =
            Map.of(
                    ThinkingLevel.NONE, 0,
                    ThinkingLevel.LOW, 256,
                    ThinkingLevel.MEDIUM, 1_024,
                    ThinkingLevel.HIGH, 4_096);

    private final double charsPerToken;
    private final int defaultOutputP50;
    private final double outputP90Multiplier;
    private final int minCalibrationSamples;
    private final double minRatioClamp;
    private final double maxRatioClamp;
    private final int imageBaseTokens;
    private final double videoTokensPerSec;
    private final double audioTokensPerSec;
    private final int documentDefaultTokens;
    private final Map<ThinkingLevel, Integer> thinkingBudgets;

    public DefaultTokenEstimator() {
        this(builder());
    }

    private DefaultTokenEstimator(Builder b) {
        this.charsPerToken = b.charsPerToken;
        this.defaultOutputP50 = b.defaultOutputP50;
        this.outputP90Multiplier = b.outputP90Multiplier;
        this.minCalibrationSamples = b.minCalibrationSamples;
        this.minRatioClamp = b.minRatioClamp;
        this.maxRatioClamp = b.maxRatioClamp;
        this.imageBaseTokens = b.imageBaseTokens;
        this.videoTokensPerSec = b.videoTokensPerSec;
        this.audioTokensPerSec = b.audioTokensPerSec;
        this.documentDefaultTokens = b.documentDefaultTokens;
        this.thinkingBudgets = Map.copyOf(b.thinkingBudgets);
    }

    public static Builder builder() {
        return new Builder();
    }

    private int countTextTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.length() / charsPerToken));
    }

    private int estimateMediaTokens(MediaItem item) {
        return switch (item.kind()) {
            case IMAGE -> {
                if (item.width() != null
                        && item.height() != null
                        && item.width() > 0
                        && item.height() > 0) {
                    if (item.width() <= 384 && item.height() <= 384) {
                        yield imageBaseTokens;
                    }
                    int tilesX = (int) Math.ceil(item.width() / 768.0);
                    int tilesY = (int) Math.ceil(item.height() / 768.0);
                    yield Math.max(imageBaseTokens, tilesX * tilesY * imageBaseTokens);
                }
                yield imageBaseTokens;
            }
            case VIDEO -> {
                double duration =
                        (item.durationSec() != null && item.durationSec() > 0.0)
                                ? item.durationSec()
                                : 10.0;
                double fps = item.fps() > 0.0 ? item.fps() : 1.0;
                yield Math.max(1, (int) Math.ceil(duration * fps * videoTokensPerSec));
            }
            case AUDIO -> {
                double duration =
                        (item.durationSec() != null && item.durationSec() > 0.0)
                                ? item.durationSec()
                                : 10.0;
                yield Math.max(1, (int) Math.ceil(duration * audioTokensPerSec));
            }
            case DOCUMENT -> {
                if (item.sizeBytes() != null && item.sizeBytes() > 0L) {
                    yield Math.max(
                            documentDefaultTokens, (int) Math.ceil(item.sizeBytes() / 16.0));
                }
                yield documentDefaultTokens;
            }
        };
    }

    @Override
    public TokenEstimate estimate(
            CallSpec spec, AccountProfile profile, CalibrationStats calibration) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(profile, "profile must not be null");

        String combinedText;
        if (!spec.systemText().isEmpty() && !spec.promptText().isEmpty()) {
            combinedText = spec.systemText() + "\n" + spec.promptText();
        } else {
            combinedText = !spec.systemText().isEmpty() ? spec.systemText() : spec.promptText();
        }

        int cacheChars = Math.max(0, Math.min(spec.cachePrefixChars(), combinedText.length()));
        String cachedText = combinedText.substring(0, cacheChars);
        String uncachedText = combinedText.substring(cacheChars);

        int rawCachedTokens = countTextTokens(cachedText);
        int rawTextTokens = countTextTokens(uncachedText);
        int rawMediaTokens = 0;
        for (MediaItem item : spec.mediaItems()) {
            rawMediaTokens += estimateMediaTokens(item);
        }
        int rawUncachedInput = rawTextTokens + rawMediaTokens;

        String baseMethod =
                charsPerToken == Math.rint(charsPerToken)
                        ? "heuristic_char" + (long) charsPerToken
                        : "heuristic_char" + charsPerToken;

        boolean hasCalibration =
                calibration != null && calibration.sampleCount() >= minCalibrationSamples;
        int calSamples = calibration != null ? calibration.sampleCount() : 0;

        int inputTokens;
        int cachedTokens;
        int outputP50;
        int outputP90;
        int thinkingP90;
        String method;

        if (hasCalibration) {
            double ratio = Math.max(minRatioClamp, Math.min(maxRatioClamp, calibration.inputRatioEwma()));
            inputTokens = Math.max(0, (int) Math.ceil(rawUncachedInput * ratio));
            cachedTokens = Math.max(0, (int) Math.ceil(rawCachedTokens * ratio));
            outputP50 = Math.max(1, calibration.outputTokensP50());
            outputP90 = Math.max(outputP50, calibration.outputTokensP90());
            thinkingP90 =
                    (profile.supportsThinking() && spec.thinkingLevel() != ThinkingLevel.NONE)
                            ? Math.max(0, calibration.thinkingTokensP90())
                            : 0;
            if (spec.expectedOutputTokens() != null && spec.expectedOutputTokens() > 0) {
                outputP50 = spec.expectedOutputTokens();
                outputP90 = Math.max(spec.expectedOutputTokens(), calibration.outputTokensP90());
            }
            method = baseMethod + "+ewma";
        } else {
            inputTokens = rawUncachedInput;
            cachedTokens = rawCachedTokens;
            outputP50 =
                    (spec.expectedOutputTokens() != null && spec.expectedOutputTokens() > 0)
                            ? spec.expectedOutputTokens()
                            : defaultOutputP50;
            outputP90 = Math.max(outputP50, (int) Math.ceil(outputP50 * outputP90Multiplier));
            thinkingP90 =
                    profile.supportsThinking()
                            ? thinkingBudgets.getOrDefault(spec.thinkingLevel(), 0)
                            : 0;
            method = baseMethod;
        }

        outputP50 = Math.min(outputP50, profile.maxOutputTokens());
        outputP90 = Math.min(outputP90, profile.maxOutputTokens());

        double costUsd =
                CostCalculator.computeCostUsd(
                        profile, inputTokens, cachedTokens, outputP90, thinkingP90);

        return new TokenEstimate(
                inputTokens,
                cachedTokens,
                outputP50,
                outputP90,
                thinkingP90,
                costUsd,
                calSamples,
                method,
                rawUncachedInput,
                rawCachedTokens);
    }

    /**
     * Fluent builder for {@link DefaultTokenEstimator}.
     */
    public static final class Builder {

        private double charsPerToken = DEFAULT_CHARS_PER_TOKEN;
        private int defaultOutputP50 = DEFAULT_OUTPUT_P50;
        private double outputP90Multiplier = DEFAULT_OUTPUT_P90_MULTIPLIER;
        private int minCalibrationSamples = DEFAULT_MIN_CALIBRATION_SAMPLES;
        private double minRatioClamp = DEFAULT_MIN_RATIO_CLAMP;
        private double maxRatioClamp = DEFAULT_MAX_RATIO_CLAMP;
        private int imageBaseTokens = DEFAULT_IMAGE_BASE_TOKENS;
        private double videoTokensPerSec = DEFAULT_VIDEO_TOKENS_PER_SEC;
        private double audioTokensPerSec = DEFAULT_AUDIO_TOKENS_PER_SEC;
        private int documentDefaultTokens = DEFAULT_DOCUMENT_TOKENS;
        private Map<ThinkingLevel, Integer> thinkingBudgets =
                new EnumMap<>(DEFAULT_THINKING_BUDGETS);

        private Builder() {}

        public Builder charsPerToken(double charsPerToken) {
            if (charsPerToken <= 0.0 || Double.isNaN(charsPerToken)) {
                throw new IllegalArgumentException(
                        "charsPerToken must be positive, got " + charsPerToken);
            }
            this.charsPerToken = charsPerToken;
            return this;
        }

        public Builder defaultOutputP50(int defaultOutputP50) {
            this.defaultOutputP50 = defaultOutputP50;
            return this;
        }

        public Builder outputP90Multiplier(double outputP90Multiplier) {
            this.outputP90Multiplier = outputP90Multiplier;
            return this;
        }

        public Builder minCalibrationSamples(int minCalibrationSamples) {
            this.minCalibrationSamples = minCalibrationSamples;
            return this;
        }

        public Builder ratioClamp(double minRatioClamp, double maxRatioClamp) {
            if (minRatioClamp <= 0.0 || maxRatioClamp < minRatioClamp) {
                throw new IllegalArgumentException("Invalid ratioClamp bounds");
            }
            this.minRatioClamp = minRatioClamp;
            this.maxRatioClamp = maxRatioClamp;
            return this;
        }

        public Builder imageBaseTokens(int imageBaseTokens) {
            this.imageBaseTokens = imageBaseTokens;
            return this;
        }

        public Builder videoTokensPerSec(double videoTokensPerSec) {
            this.videoTokensPerSec = videoTokensPerSec;
            return this;
        }

        public Builder audioTokensPerSec(double audioTokensPerSec) {
            this.audioTokensPerSec = audioTokensPerSec;
            return this;
        }

        public Builder documentDefaultTokens(int documentDefaultTokens) {
            this.documentDefaultTokens = documentDefaultTokens;
            return this;
        }

        public Builder thinkingBudgets(Map<ThinkingLevel, Integer> thinkingBudgets) {
            this.thinkingBudgets = new EnumMap<>(thinkingBudgets);
            return this;
        }

        public DefaultTokenEstimator build() {
            return new DefaultTokenEstimator(this);
        }
    }
}
