package io.github.willkergomes.agentkit.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Idempotent schema initializer and JDBC transaction utility for {@link JdbcQuotaLedger} and
 * {@link JdbcActorQuotaStore}.
 */
public final class JdbcSchemaInitializer {

    private final DataSource dataSource;
    private final JdbcDialect dialect;

    public JdbcSchemaInitializer(DataSource dataSource) {
        this(dataSource, JdbcDialect.detect(dataSource));
    }

    public JdbcSchemaInitializer(DataSource dataSource, JdbcDialect dialect) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.dialect = Objects.requireNonNull(dialect, "dialect must not be null");
    }

    public JdbcDialect dialect() {
        return dialect;
    }

    public void initialize() {
        initialize(dataSource, dialect);
    }

    public static void initialize(DataSource dataSource) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        initialize(dataSource, JdbcDialect.detect(dataSource));
    }

    public static void initialize(DataSource dataSource, JdbcDialect dialect) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        Objects.requireNonNull(dialect, "dialect must not be null");

        try (Connection conn = dataSource.getConnection()) {
            if (dialect == JdbcDialect.SQLITE) {
                try (Statement pragma = conn.createStatement()) {
                    pragma.execute("PRAGMA journal_mode=WAL");
                    pragma.execute("PRAGMA synchronous=NORMAL");
                    pragma.execute("PRAGMA busy_timeout=5000");
                }
            }
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                for (String ddl : dialect.ddlStatements()) {
                    stmt.execute(ddl);
                }
                conn.commit();
            } catch (SQLException ex) {
                rollbackQuietly(conn, ex);
                throw new JdbcStoreException("Failed to initialize JDBC schema for " + dialect, ex);
            } finally {
                restoreAutoCommit(conn, prevAutoCommit);
            }
        } catch (SQLException ex) {
            throw new JdbcStoreException("Failed to open JDBC connection for schema init", ex);
        }
    }

    @FunctionalInterface
    interface SqlWork<T> {
        T execute(Connection connection) throws SQLException;
    }

    static <T> T inTransaction(
            DataSource dataSource, JdbcDialect dialect, String operation, SqlWork<T> work) {
        try (Connection conn = dataSource.getConnection()) {
            dialect.configureConnection(conn);
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                T result = work.execute(conn);
                conn.commit();
                return result;
            } catch (SQLException ex) {
                rollbackQuietly(conn, ex);
                throw new JdbcStoreException("JDBC failure during " + operation, ex);
            } catch (RuntimeException ex) {
                rollbackQuietly(conn, ex);
                throw ex;
            } finally {
                restoreAutoCommit(conn, prevAutoCommit);
            }
        } catch (SQLException ex) {
            throw new JdbcStoreException("Failed to acquire JDBC connection for " + operation, ex);
        }
    }

    static void setNullableString(PreparedStatement ps, int index, String value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    static void setNullableInt(PreparedStatement ps, int index, Integer value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    static Integer getNullableInt(ResultSet rs, String column) throws SQLException {
        int val = rs.getInt(column);
        return rs.wasNull() ? null : val;
    }

    static Instant getNullableInstant(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : Instant.ofEpochMilli(val);
    }

    private static void rollbackQuietly(Connection conn, Throwable primary) {
        try {
            conn.rollback();
        } catch (SQLException rollbackEx) {
            primary.addSuppressed(rollbackEx);
        }
    }

    private static void restoreAutoCommit(Connection conn, boolean prevAutoCommit) {
        try {
            conn.setAutoCommit(prevAutoCommit);
        } catch (SQLException ignored) {
            // Connection is about to be closed in try-with-resources.
        }
    }
}
