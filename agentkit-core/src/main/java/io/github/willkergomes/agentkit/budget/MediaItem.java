package io.github.willkergomes.agentkit.budget;

import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * Immutable descriptor for multimodal inputs used during pre-flight token estimation and calls.
 */
public record MediaItem(
        MediaKind kind,
        String mimeType,
        Integer width,
        Integer height,
        Double durationSec,
        double fps,
        Long sizeBytes,
        byte[] dataBytes,
        String inlineB64) {

    public MediaItem {
        Objects.requireNonNull(kind, "kind must not be null");
        mimeType = mimeType == null ? "application/octet-stream" : mimeType;
        fps = fps <= 0.0 ? 1.0 : fps;
        dataBytes = dataBytes == null ? null : dataBytes.clone();
    }

    @Override
    public byte[] dataBytes() {
        return dataBytes == null ? null : dataBytes.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MediaItem other)) {
            return false;
        }
        return Double.compare(fps, other.fps) == 0
                && kind == other.kind
                && Objects.equals(mimeType, other.mimeType)
                && Objects.equals(width, other.width)
                && Objects.equals(height, other.height)
                && Objects.equals(durationSec, other.durationSec)
                && Objects.equals(sizeBytes, other.sizeBytes)
                && Arrays.equals(dataBytes, other.dataBytes)
                && Objects.equals(inlineB64, other.inlineB64);
    }

    @Override
    public int hashCode() {
        int result =
                Objects.hash(
                        kind, mimeType, width, height, durationSec, fps, sizeBytes, inlineB64);
        result = 31 * result + Arrays.hashCode(dataBytes);
        return result;
    }

    public String toBase64() {
        if (inlineB64 != null) {
            return inlineB64;
        }
        if (dataBytes != null) {
            return Base64.getEncoder().encodeToString(dataBytes);
        }
        return null;
    }

    public long encodedSizeBytes() {
        if (dataBytes != null) {
            return dataBytes.length;
        }
        if (inlineB64 != null) {
            String stripped = inlineB64.trim();
            int end = stripped.length();
            while (end > 0 && stripped.charAt(end - 1) == '=') {
                end--;
            }
            return (end * 3L) / 4L;
        }
        return sizeBytes == null ? 0L : sizeBytes;
    }

    public static MediaItem image(int width, int height) {
        return builder(MediaKind.IMAGE).width(width).height(height).build();
    }

    public static MediaItem video(double durationSec, double fps) {
        return builder(MediaKind.VIDEO).durationSec(durationSec).fps(fps).build();
    }

    public static MediaItem audio(double durationSec) {
        return builder(MediaKind.AUDIO).durationSec(durationSec).build();
    }

    public static MediaItem document(long sizeBytes) {
        return builder(MediaKind.DOCUMENT).sizeBytes(sizeBytes).build();
    }

    public static Builder builder(MediaKind kind) {
        return new Builder(kind);
    }

    /**
     * Fluent builder for {@link MediaItem}.
     */
    public static final class Builder {

        private final MediaKind kind;
        private String mimeType = "application/octet-stream";
        private Integer width;
        private Integer height;
        private Double durationSec;
        private double fps = 1.0;
        private Long sizeBytes;
        private byte[] dataBytes;
        private String inlineB64;

        private Builder(MediaKind kind) {
            this.kind = kind;
        }

        public Builder mimeType(String mimeType) {
            this.mimeType = mimeType;
            return this;
        }

        public Builder width(Integer width) {
            this.width = width;
            return this;
        }

        public Builder height(Integer height) {
            this.height = height;
            return this;
        }

        public Builder durationSec(Double durationSec) {
            this.durationSec = durationSec;
            return this;
        }

        public Builder fps(double fps) {
            this.fps = fps;
            return this;
        }

        public Builder sizeBytes(Long sizeBytes) {
            this.sizeBytes = sizeBytes;
            return this;
        }

        public Builder dataBytes(byte[] dataBytes) {
            this.dataBytes = dataBytes;
            return this;
        }

        public Builder inlineB64(String inlineB64) {
            this.inlineB64 = inlineB64;
            return this;
        }

        public MediaItem build() {
            return new MediaItem(
                    kind, mimeType, width, height, durationSec, fps, sizeBytes, dataBytes,
                    inlineB64);
        }
    }
}
