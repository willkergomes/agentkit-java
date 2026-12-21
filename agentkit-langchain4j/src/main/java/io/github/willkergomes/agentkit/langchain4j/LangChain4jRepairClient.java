package io.github.willkergomes.agentkit.langchain4j;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import io.github.willkergomes.agentkit.structured.RepairClient;
import io.github.willkergomes.agentkit.structured.RepairResponse;
import java.util.Objects;

/**
 * {@link RepairClient} implementation backed by a LangChain4j {@link ChatModel}.
 */
public final class LangChain4jRepairClient implements RepairClient {

    private final ChatModel chatModel;

    /**
     * Creates a repair client delegating stateless repair prompts to {@code chatModel}.
     */
    public LangChain4jRepairClient(ChatModel chatModel) {
        this.chatModel = Objects.requireNonNull(chatModel, "chatModel must not be null");
    }

    @Override
    public RepairResponse repair(String prompt, String thinkingLevel) {
        Objects.requireNonNull(prompt, "prompt must not be null");
        long startNanos = System.nanoTime();
        ChatRequest request = ChatRequest.builder().messages(UserMessage.from(prompt)).build();
        ChatResponse response = chatModel.chat(request);
        long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);

        String rawText =
                (response != null
                                && response.aiMessage() != null
                                && response.aiMessage().text() != null)
                        ? response.aiMessage().text()
                        : "";
        String model =
                (response != null && response.modelName() != null) ? response.modelName() : "";
        TokenUsage usage = response != null ? response.tokenUsage() : null;
        int inputTokens =
                usage != null && usage.inputTokenCount() != null
                        ? Math.max(0, usage.inputTokenCount())
                        : 0;
        int outputTokens =
                usage != null && usage.outputTokenCount() != null
                        ? Math.max(0, usage.outputTokenCount())
                        : 0;

        return new RepairResponse(rawText, model, inputTokens, outputTokens, 0, latencyMs);
    }
}
