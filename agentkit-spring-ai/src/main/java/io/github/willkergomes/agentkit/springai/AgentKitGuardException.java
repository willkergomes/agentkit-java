package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.safety.GuardRejectionReason;
import io.github.willkergomes.agentkit.safety.GuardResult;
import java.util.List;
import java.util.Objects;

/**
 * Runtime exception thrown by {@link AgentKitSafetyCallAdvisor} when untrusted input is rejected.
 * Carries only {@link GuardRejectionReason} and rule flags; never stores or exposes raw secrets or PII.
 */
public final class AgentKitGuardException extends RuntimeException {

    private final GuardRejectionReason reason;
    private final List<String> flags;

    /**
     * Creates an exception carrying the rejection reason and rule flags.
     */
    public AgentKitGuardException(GuardRejectionReason reason, List<String> flags) {
        super(formatMessage(reason, flags));
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.flags = flags == null ? List.of() : List.copyOf(flags);
    }

    /**
     * Creates an exception from a {@link GuardResult.Rejected} without copying arbitrary detail text.
     */
    public AgentKitGuardException(GuardResult.Rejected rejected) {
        this(
                Objects.requireNonNull(rejected, "rejected must not be null").reason(),
                rejected.flags());
    }

    public GuardRejectionReason reason() {
        return reason;
    }

    public List<String> flags() {
        return flags;
    }

    private static String formatMessage(GuardRejectionReason reason, List<String> flags) {
        Objects.requireNonNull(reason, "reason must not be null");
        if (flags == null || flags.isEmpty()) {
            return "Input rejected by AgentKit guard [" + reason + "]";
        }
        return "Input rejected by AgentKit guard [" + reason + "]: flags="
                + String.join(", ", flags);
    }
}
