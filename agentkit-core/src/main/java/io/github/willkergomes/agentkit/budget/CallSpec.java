package io.github.willkergomes.agentkit.budget;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Domain-agnostic immutable description of a planned LLM call.
 */
public record CallSpec(
        String taskType,
        String systemText,
        String promptText,
        List<MediaItem> mediaItems,
        int cachePrefixChars,
        Integer expectedOutputTokens,
        ThinkingLevel thinkingLevel,
        boolean requiresVision,
        boolean requiresVideo,
        Double maxCostUsd,
        boolean allowBatchDefer,
        boolean allowDowngrade,
        Map<String, Object> metadata) {

    public CallSpec {
        Objects.requireNonNull(taskType, "taskType must not be null");
        systemText = systemText == null ? "" : systemText;
        promptText = promptText == null ? "" : promptText;
        mediaItems = mediaItems == null ? List.of() : List.copyOf(mediaItems);
        thinkingLevel = thinkingLevel == null ? ThinkingLevel.NONE : thinkingLevel;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public Modality modality() {
        return (requiresVision || requiresVideo || !mediaItems.isEmpty())
                ? Modality.MULTIMODAL
                : Modality.TEXT;
    }

    public CallSpec withThinkingLevel(ThinkingLevel level) {
        return new CallSpec(
                taskType,
                systemText,
                promptText,
                mediaItems,
                cachePrefixChars,
                expectedOutputTokens,
                level,
                requiresVision,
                requiresVideo,
                maxCostUsd,
                allowBatchDefer,
                allowDowngrade,
                metadata);
    }

    public static Builder builder(String taskType) {
        return new Builder(taskType);
    }

    /**
     * Fluent builder for {@link CallSpec}.
     */
    public static final class Builder {

        private final String taskType;
        private String systemText = "";
        private String promptText = "";
        private List<MediaItem> mediaItems = List.of();
        private int cachePrefixChars = 0;
        private Integer expectedOutputTokens;
        private ThinkingLevel thinkingLevel = ThinkingLevel.NONE;
        private boolean requiresVision = false;
        private boolean requiresVideo = false;
        private Double maxCostUsd;
        private boolean allowBatchDefer = false;
        private boolean allowDowngrade = true;
        private Map<String, Object> metadata = Map.of();

        private Builder(String taskType) {
            this.taskType = taskType;
        }

        public Builder systemText(String systemText) {
            this.systemText = systemText;
            return this;
        }

        public Builder promptText(String promptText) {
            this.promptText = promptText;
            return this;
        }

        public Builder mediaItems(List<MediaItem> mediaItems) {
            this.mediaItems = mediaItems;
            return this;
        }

        public Builder cachePrefixChars(int cachePrefixChars) {
            this.cachePrefixChars = cachePrefixChars;
            return this;
        }

        public Builder expectedOutputTokens(Integer expectedOutputTokens) {
            this.expectedOutputTokens = expectedOutputTokens;
            return this;
        }

        public Builder thinkingLevel(ThinkingLevel thinkingLevel) {
            this.thinkingLevel = thinkingLevel;
            return this;
        }

        public Builder requiresVision(boolean requiresVision) {
            this.requiresVision = requiresVision;
            return this;
        }

        public Builder requiresVideo(boolean requiresVideo) {
            this.requiresVideo = requiresVideo;
            return this;
        }

        public Builder maxCostUsd(Double maxCostUsd) {
            this.maxCostUsd = maxCostUsd;
            return this;
        }

        public Builder allowBatchDefer(boolean allowBatchDefer) {
            this.allowBatchDefer = allowBatchDefer;
            return this;
        }

        public Builder allowDowngrade(boolean allowDowngrade) {
            this.allowDowngrade = allowDowngrade;
            return this;
        }

        public Builder metadata(Map<String, Object> metadata) {
            this.metadata = metadata;
            return this;
        }

        public CallSpec build() {
            return new CallSpec(
                    taskType,
                    systemText,
                    promptText,
                    mediaItems,
                    cachePrefixChars,
                    expectedOutputTokens,
                    thinkingLevel,
                    requiresVision,
                    requiresVideo,
                    maxCostUsd,
                    allowBatchDefer,
                    allowDowngrade,
                    metadata);
        }
    }
}
