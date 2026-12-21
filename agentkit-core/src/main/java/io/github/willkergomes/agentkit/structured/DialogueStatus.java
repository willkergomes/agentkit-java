package io.github.willkergomes.agentkit.structured;

/**
 * Lifecycle status of a multi-turn {@link ConversationalDraftEngine} dialogue.
 */
public enum DialogueStatus {
    COLLECTING,
    DRAFT_READY,
    MAX_TURNS_REACHED,
    HANDLED_LOCALLY
}
