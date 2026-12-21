package io.github.willkergomes.agentkit.store.jdbc;

/**
 * Unchecked exception wrapping JDBC {@link java.sql.SQLException} failures with operation context.
 */
public class JdbcStoreException extends RuntimeException {

    public JdbcStoreException(String message) {
        super(message);
    }

    public JdbcStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
