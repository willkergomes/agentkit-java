package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.safety.GuardResult;
import io.github.willkergomes.agentkit.safety.InputGuard;
import java.util.Objects;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;

/**
 * Spring AI 2.1 {@link CallAdvisor} running deterministic zero-token {@link InputGuard}
 * inspection before forwarding the prompt to the next advisor in the chain.
 */
public final class AgentKitSafetyCallAdvisor implements CallAdvisor {

    public static final int DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 100;

    private final InputGuard inputGuard;
    private final AgentKitMetrics metrics;
    private final int order;

    /**
     * Creates a safety advisor without metrics at {@link #DEFAULT_ORDER}.
     */
    public AgentKitSafetyCallAdvisor(InputGuard inputGuard) {
        this(inputGuard, null, DEFAULT_ORDER);
    }

    /**
     * Creates a safety advisor with optional {@link AgentKitMetrics} at {@link #DEFAULT_ORDER}.
     */
    public AgentKitSafetyCallAdvisor(InputGuard inputGuard, AgentKitMetrics metrics) {
        this(inputGuard, metrics, DEFAULT_ORDER);
    }

    /**
     * Creates a safety advisor with explicit {@link InputGuard}, optional metrics, and execution order.
     */
    public AgentKitSafetyCallAdvisor(InputGuard inputGuard, AgentKitMetrics metrics, int order) {
        this.inputGuard = Objects.requireNonNull(inputGuard, "inputGuard must not be null");
        this.metrics = metrics;
        this.order = order;
    }

    @Override
    public String getName() {
        return "AgentKitSafetyCallAdvisor";
    }

    @Override
    public int getOrder() {
        return order;
    }

    @Override
    public ChatClientResponse adviseCall(
            ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
        Objects.requireNonNull(chatClientRequest, "chatClientRequest must not be null");
        Objects.requireNonNull(callAdvisorChain, "callAdvisorChain must not be null");

        Prompt prompt = chatClientRequest.prompt();
        UserMessage userMessage = prompt.getUserMessage();
        String rawText =
                (userMessage != null && userMessage.getText() != null)
                        ? userMessage.getText()
                        : "";

        GuardResult result = inputGuard.inspect(rawText);
        return switch (result) {
            case GuardResult.Rejected rejected -> {
                if (metrics != null) {
                    metrics.recordRejection(rejected.reason());
                }
                throw new AgentKitGuardException(rejected);
            }
            case GuardResult.Allowed allowed -> {
                if (metrics != null && allowed.redactions().totalRedactions() > 0) {
                    metrics.recordRedactions(allowed.redactions());
                }
                Prompt updatedPrompt =
                        userMessage != null
                                ? prompt.augmentUserMessage(allowed.wrappedText())
                                : prompt;
                ChatClientRequest updatedRequest =
                        chatClientRequest.mutate().prompt(updatedPrompt).build();
                yield callAdvisorChain.nextCall(updatedRequest);
            }
        };
    }
}
