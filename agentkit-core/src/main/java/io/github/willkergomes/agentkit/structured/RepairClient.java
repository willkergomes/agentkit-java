package io.github.willkergomes.agentkit.structured;

/**
 * Stateless repair model client SPI invoked only when extraction or verification fails.
 */
@FunctionalInterface
public interface RepairClient {

    /**
     * Executes a single stateless repair prompt at the requested thinking level.
     */
    RepairResponse repair(String prompt, String thinkingLevel);
}
