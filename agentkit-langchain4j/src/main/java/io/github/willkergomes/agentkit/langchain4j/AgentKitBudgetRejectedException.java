package io.github.willkergomes.agentkit.langchain4j;

import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.budget.RoutingDecision;
import java.util.Objects;

/**
 * Runtime exception thrown when {@link AgentKitBudgetChatModel} rejects or defers a call
 * during pre-flight budget or actor-quota admission control.
 */
public final class AgentKitBudgetRejectedException extends RuntimeException {

    private final RoutingAction action;
    private final String reason;
    private final double waitSeconds;

    /**
     * Creates a rejection exception carrying the routing action, reason, and suggested wait time.
     */
    public AgentKitBudgetRejectedException(
            RoutingAction action, String reason, double waitSeconds) {
        super(formatMessage(action, reason, waitSeconds));
        this.action = Objects.requireNonNull(action, "action must not be null");
        this.reason = reason == null ? "" : reason;
        if (Double.isNaN(waitSeconds) || waitSeconds < 0.0) {
            throw new IllegalArgumentException(
                    "waitSeconds must be >= 0.0, got " + waitSeconds);
        }
        this.waitSeconds = waitSeconds;
    }

    /**
     * Creates a rejection exception directly from a non-admitted {@link RoutingDecision}.
     */
    public AgentKitBudgetRejectedException(RoutingDecision decision) {
        this(
                Objects.requireNonNull(decision, "decision must not be null").action(),
                decision.reason(),
                decision.waitSeconds());
    }

    public RoutingAction action() {
        return action;
    }

    public String reason() {
        return reason;
    }

    public double waitSeconds() {
        return waitSeconds;
    }

    private static String formatMessage(RoutingAction action, String reason, double waitSeconds) {
        Objects.requireNonNull(action, "action must not be null");
        String safeReason = reason == null ? "" : reason;
        if (waitSeconds > 0.0) {
            return "Budget rejected [" + action + "]: " + safeReason
                    + " (wait=" + waitSeconds + "s)";
        }
        return "Budget rejected [" + action + "]: " + safeReason;
    }
}
