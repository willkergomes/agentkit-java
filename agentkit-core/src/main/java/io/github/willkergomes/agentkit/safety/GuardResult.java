package io.github.willkergomes.agentkit.safety;

import java.util.List;
import java.util.Objects;

/**
 * Sealed outcome of {@link InputGuard#inspect(String)}.
 */
public sealed interface GuardResult permits GuardResult.Allowed, GuardResult.Rejected {

    /**
     * Returns {@code true} if the input passed inspection.
     */
    default boolean allowed() {
        return this instanceof Allowed;
    }

    /**
     * Input passed inspection, optionally redacted and wrapped in an untrusted envelope.
     */
    record Allowed(
            String sanitizedText,
            String wrappedText,
            RedactionResult redactions,
            List<String> flags)
            implements GuardResult {

        public Allowed {
            Objects.requireNonNull(sanitizedText, "sanitizedText must not be null");
            Objects.requireNonNull(wrappedText, "wrappedText must not be null");
            Objects.requireNonNull(redactions, "redactions must not be null");
            flags = flags == null ? List.of() : List.copyOf(flags);
        }

        @Override
        public String toString() {
            return "Allowed[redactions=" + redactions + ", flags=" + flags + "]";
        }
    }

    /**
     * Input failed inspection with a deterministic rejection reason and optional flags.
     */
    record Rejected(GuardRejectionReason reason, String detail, List<String> flags)
            implements GuardResult {

        public Rejected {
            Objects.requireNonNull(reason, "reason must not be null");
            Objects.requireNonNull(detail, "detail must not be null");
            flags = flags == null ? List.of() : List.copyOf(flags);
        }
    }
}
