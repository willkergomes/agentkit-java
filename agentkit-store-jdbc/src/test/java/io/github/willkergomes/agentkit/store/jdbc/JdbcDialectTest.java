package io.github.willkergomes.agentkit.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

class JdbcDialectTest {

    @TempDir Path tempDir;

    @Test
    void detectsAllSupportedDialectsFromMetadata() {
        assertEquals(
                JdbcDialect.POSTGRESQL,
                JdbcDialect.fromMetadata(
                        "PostgreSQL", "jdbc:postgresql://localhost:5432/agentkit"));
        assertEquals(
                JdbcDialect.POSTGRESQL,
                JdbcDialect.fromMetadata(null, "jdbc:postgresql://db.internal/app"));
        assertEquals(
                JdbcDialect.SQLITE,
                JdbcDialect.fromMetadata("SQLite", "jdbc:sqlite:/tmp/agentkit.db"));
        assertEquals(
                JdbcDialect.SQLITE,
                JdbcDialect.fromMetadata("", "jdbc:sqlite:file:memdb1?mode=memory"));
        assertEquals(
                JdbcDialect.H2,
                JdbcDialect.fromMetadata("H2", "jdbc:h2:mem:test;DB_CLOSE_DELAY=-1"));
        assertEquals(
                JdbcDialect.H2,
                JdbcDialect.fromMetadata(null, "jdbc:h2:file:/tmp/test"));

        assertThrows(
                IllegalArgumentException.class,
                () -> JdbcDialect.fromMetadata("MySQL", "jdbc:mysql://localhost/test"));
    }

    @Test
    void detectsDialectFromRealAndProxiedDataSources() throws SQLException {
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL("jdbc:h2:mem:dialect_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        assertEquals(JdbcDialect.H2, JdbcDialect.detect(h2));

        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite:" + tempDir.resolve("dialect.db"));
        assertEquals(JdbcDialect.SQLITE, JdbcDialect.detect(sqlite));

        DatabaseMetaData pgMeta =
                (DatabaseMetaData)
                        Proxy.newProxyInstance(
                                JdbcDialectTest.class.getClassLoader(),
                                new Class<?>[] {DatabaseMetaData.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "getDatabaseProductName" -> "PostgreSQL";
                                            case "getURL" -> "jdbc:postgresql://localhost:5432/db";
                                            default -> null;
                                        });
        Connection pgConn =
                (Connection)
                        Proxy.newProxyInstance(
                                JdbcDialectTest.class.getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "getMetaData" -> pgMeta;
                                            case "close" -> null;
                                            default -> null;
                                        });
        DataSource pgDs =
                (DataSource)
                        Proxy.newProxyInstance(
                                JdbcDialectTest.class.getClassLoader(),
                                new Class<?>[] {DataSource.class},
                                (proxy, method, args) ->
                                        "getConnection".equals(method.getName()) ? pgConn : null);
        assertEquals(JdbcDialect.POSTGRESQL, JdbcDialect.detect(pgDs));

        DataSource failingDs =
                (DataSource)
                        Proxy.newProxyInstance(
                                JdbcDialectTest.class.getClassLoader(),
                                new Class<?>[] {DataSource.class},
                                (proxy, method, args) -> {
                                    throw new SQLException("connect failed");
                                });
        assertThrows(JdbcStoreException.class, () -> JdbcDialect.detect(failingDs));
    }

    @Test
    void ddlStatementsContainAllSevenTablesIndexesAndDialectPk() {
        List<String> tables =
                List.of(
                        "call_events",
                        "reservations",
                        "calibration_stats",
                        "circuit_breakers",
                        "header_snapshots",
                        "actor_usage_events",
                        "actor_reservations");
        List<String> indexes =
                List.of(
                        "idx_call_events_profile_ts",
                        "idx_call_events_group_ts",
                        "idx_call_events_calib",
                        "idx_call_events_ts",
                        "idx_reservations_profile_exp",
                        "idx_reservations_group_exp",
                        "idx_reservations_exp",
                        "idx_actor_events_actor_ts",
                        "idx_actor_events_actor_scope",
                        "idx_actor_events_ts",
                        "idx_actor_res_actor_exp",
                        "idx_actor_res_exp");

        for (JdbcDialect dialect : JdbcDialect.values()) {
            String joined = String.join("\n", dialect.ddlStatements());
            for (String table : tables) {
                assertTrue(
                        joined.contains("CREATE TABLE IF NOT EXISTS " + table),
                        dialect + " missing table " + table);
            }
            for (String index : indexes) {
                assertTrue(
                        joined.contains("CREATE INDEX IF NOT EXISTS " + index),
                        dialect + " missing index " + index);
            }
            assertTrue(
                    joined.contains(dialect.autoIncrementPrimaryKey()),
                    dialect + " missing PK syntax");
        }
    }

    @Test
    void schemaInitializerIsIdempotentAndEnablesSqliteWal() throws SQLException {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite:" + tempDir.resolve("wal_init.db"));

        JdbcSchemaInitializer initializer = new JdbcSchemaInitializer(sqlite);
        assertEquals(JdbcDialect.SQLITE, initializer.dialect());
        initializer.initialize();
        initializer.initialize();

        try (Connection conn = sqlite.getConnection();
                Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery("PRAGMA journal_mode")) {
            assertTrue(rs.next());
            assertEquals("wal", rs.getString(1).toLowerCase());
        }
    }
}
