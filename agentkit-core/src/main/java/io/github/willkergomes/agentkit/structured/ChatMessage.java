package io.github.willkergomes.agentkit.structured;

import java.util.Objects;

/**
 * Immutable chat history entry for {@link ConversationalDraftEngine}.
 */
public record ChatMessage(String role, String content) {

    public ChatMessage {
        Objects.requireNonNull(role, "role must not be null");
        content = content == null ? "" : content;
    }
}
