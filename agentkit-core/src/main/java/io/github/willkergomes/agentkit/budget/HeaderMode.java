package io.github.willkergomes.agentkit.budget;

/**
 * How provider HTTP rate-limit headers are reconciled with local ledger tracking.
 */
public enum HeaderMode {
    CONSERVATIVE,
    AUTHORITATIVE,
    IGNORE
}
