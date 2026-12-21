package io.github.willkergomes.agentkit.structured;

/**
 * Model client SPI for conversational draft completion turns.
 */
@FunctionalInterface
public interface DraftModelClient {

    /**
     * Executes a single draft turn prompt at the requested thinking level.
     */
    RepairResponse complete(String prompt, String thinkingLevel);
}
