package io.github.willkergomes.agentkit.budget;

import java.util.Objects;

/**
 * Unchecked exception raised by provider adapters carrying a classified {@link ProviderError}.
 */
public class ProviderCallException extends RuntimeException {

    private final ProviderError error;

    public ProviderCallException(ProviderError error) {
        super("[" + Objects.requireNonNull(error, "error must not be null").kind() + "] "
                + error.message());
        this.error = error;
    }

    public ProviderCallException(ProviderError error, Throwable cause) {
        super(
                "[" + Objects.requireNonNull(error, "error must not be null").kind() + "] "
                        + error.message(),
                cause);
        this.error = error;
    }

    public ProviderError error() {
        return error;
    }
}
