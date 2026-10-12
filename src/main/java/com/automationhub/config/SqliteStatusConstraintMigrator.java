package com.automationhub.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

@Component
@Order(50)
public class SqliteStatusConstraintMigrator implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SqliteStatusConstraintMigrator.class);

    private static final String OLD_CHECK =
            "status in ('QUEUED','RUNNING','PASSED','FAILED','CANCELLED')";
    private static final String NEW_CHECK =
            "status in ('QUEUED','RUNNING','PASSED','FAILED','CANCELLED','SKIPPED')";

    private final DataSource dataSource;

    public SqliteStatusConstraintMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            patchTable(connection, "run_steps");
            patchTable(connection, "test_runs");
        }
    }

    private void patchTable(Connection connection, String table) throws Exception {
        String ddl;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name=?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                ddl = rs.getString(1);
            }
        }
        if (ddl == null || ddl.contains("'SKIPPED'")) {
            return;
        }
        if (!ddl.contains(OLD_CHECK)) {
            LOG.warn("Did not patch {} CHECK; unexpected DDL: {}", table, ddl);
            return;
        }
        String updated = ddl.replace(OLD_CHECK, NEW_CHECK);
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA writable_schema=ON");
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE sqlite_master SET sql=? WHERE type='table' AND name=?")) {
                update.setString(1, updated);
                update.setString(2, table);
                update.executeUpdate();
            }
            st.execute("PRAGMA writable_schema=OFF");
        }
        LOG.info("Added SKIPPED to {} status CHECK constraint", table);
    }
}
