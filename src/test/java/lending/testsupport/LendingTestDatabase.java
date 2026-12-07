package lending.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * A real PostgreSQL started once per test run with Testcontainers (Docker must be running).
 * Used by the tests that do not start Spring.
 */
public final class LendingTestDatabase {

    private static final PostgreSQLContainer<?> POSTGRES_16 = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES_16.start();
    }

    private LendingTestDatabase() {
    }

    /** Drops every table, recreates the schema and returns a DataSource for it. */
    public static DataSource freshDatabase() {
        PGSimpleDataSource testDataSource = new PGSimpleDataSource();
        testDataSource.setUrl(POSTGRES_16.getJdbcUrl());
        testDataSource.setUser(POSTGRES_16.getUsername());
        testDataSource.setPassword(POSTGRES_16.getPassword());
        execute(testDataSource, "drop table if exists idempotency_record, issue, item cascade");
        for (String sqlStatement : schemaStatements()) {
            execute(testDataSource, sqlStatement);
        }
        return testDataSource;
    }

    public static void execute(DataSource testDataSource, String sql, Object... params) {
        try (Connection dbConnection = testDataSource.getConnection();
             PreparedStatement sqlStatement = dbConnection.prepareStatement(sql)) {
            bind(sqlStatement, params);
            sqlStatement.execute();
        } catch (SQLException failure) {
            throw new IllegalStateException(sql, failure);
        }
    }

    public static long count(DataSource testDataSource, String sql, Object... params) {
        try (Connection dbConnection = testDataSource.getConnection();
             PreparedStatement sqlStatement = dbConnection.prepareStatement(sql)) {
            bind(sqlStatement, params);
            try (ResultSet countRow = sqlStatement.executeQuery()) {
                countRow.next();
                return countRow.getLong(1);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException(sql, failure);
        }
    }

    public static long activeIssues(DataSource testDataSource, String itemCode) {
        return count(testDataSource,
                "select count(*) from issue where item_code = ? and returned_at is null", itemCode);
    }

    public static long allIssueRows(DataSource testDataSource) {
        return count(testDataSource, "select count(*) from issue");
    }

    private static void bind(PreparedStatement sqlStatement, Object... params) throws SQLException {
        for (int paramIndex = 0; paramIndex < params.length; paramIndex++) {
            sqlStatement.setObject(paramIndex + 1, params[paramIndex]);
        }
    }

    private static String[] schemaStatements() {
        try (InputStream schemaFile = LendingTestDatabase.class.getResourceAsStream("/db/lending-schema.sql")) {
            String schemaScript = new String(schemaFile.readAllBytes(), StandardCharsets.UTF_8);
            StringBuilder schemaWithoutComments = new StringBuilder();
            for (String scriptLine : schemaScript.split("\n")) {
                if (!scriptLine.strip().startsWith("--")) {
                    schemaWithoutComments.append(scriptLine).append('\n');
                }
            }
            return java.util.Arrays.stream(schemaWithoutComments.toString().split(";"))
                    .map(String::strip)
                    .filter(statementText -> !statementText.isEmpty())
                    .toArray(String[]::new);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read db/lending-schema.sql", failure);
        }
    }
}
