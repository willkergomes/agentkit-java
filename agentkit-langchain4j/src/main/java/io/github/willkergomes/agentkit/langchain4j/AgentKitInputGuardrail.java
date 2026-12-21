package io.github.willkergomes.agentkit.langchain4j;

import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.InputGuardrailResult;
import io.github.willkergomes.agentkit.safety.GuardResult;
import io.github.willkergomes.agentkit.safety.InputGuard;
import java.util.Objects;

/**
 * LangChain4j {@link InputGuardrail} delegating deterministic zero-token validation,
 * PII/secret redaction, and envelope wrapping to {@link InputGuard}.
 *
 * <p>Never stores or echoes raw secrets or PII in guardrail failure messages.
 */
public final class AgentKitInputGuardrail implements InputGuardrail {

    private final InputGuard guard;

    /**
     * Creates a guardrail backed by a default {@link InputGuard}.
     */
    public AgentKitInputGuardrail() {
        this(new InputGuard());
    }

    /**
     * Creates a guardrail delegating to {@code guard}.
     */
    public AgentKitInputGuardrail(InputGuard guard) {
        this.guard = Objects.requireNonNull(guard, "guard must not be null");
    }

    public InputGuard guard() {
        return guard;
    }

    @Override
    public InputGuardrailResult validate(UserMessage userMessage) {
        String rawText = extractText(userMessage);
        GuardResult result = guard.inspect(rawText);
        return switch (result) {
            case GuardResult.Allowed allowed -> successWith(allowed.wrappedText());
            case GuardResult.Rejected rejected -> failure(formatFailure(rejected));
        };
    }

    private static String extractText(UserMessage userMessage) {
        if (userMessage == null) {
            return "";
        }
        if (userMessage.hasSingleText()) {
            String single = userMessage.singleText();
            return single == null ? "" : single;
        }
        StringBuilder sb = new StringBuilder();
        for (Content content : userMessage.contents()) {
            if (content instanceof TextContent textContent && textContent.text() != null) {
                if (!sb.isEmpty()) {
                    sb.append('\n');
                }
                sb.append(textContent.text());
            }
        }
        return sb.toString();
    }

    private static String formatFailure(GuardResult.Rejected rejected) {
        StringBuilder sb = new StringBuilder("Input rejected [")
                .append(rejected.reason())
                .append("]: ")
                .append(rejected.detail());
        if (!rejected.flags().isEmpty()) {
            sb.append(" (flags=").append(String.join(", ", rejected.flags())).append(')');
        }
        return sb.toString();
    }
}
