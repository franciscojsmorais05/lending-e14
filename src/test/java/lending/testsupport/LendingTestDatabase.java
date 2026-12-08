package lending.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IssueItemUseCase;
import lending.issues.infra.JdbcIssueRepository;
import lending.issues.infra.JdbcStaffApprovalRepository;
import lending.shared.jdbc.JdbcTransactions;

/**
 * A real PostgreSQL started once per test run with Testcontainers (Docker must be running).
 * Used by the tests that do not start Spring.
 */
public final class LendingTestDatabase {

    /** Every test runs at the same moment, so due dates and approval expiry are predictable. */
    public static final Instant DESK_TIME = Instant.parse("2026-12-10T10:00:00Z");
    public static final Clock DESK_CLOCK = Clock.fixed(DESK_TIME, ZoneOffset.UTC);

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
        execute(testDataSource, "drop schema public cascade");
        execute(testDataSource, "create schema public");
        for (String sqlStatement : schemaStatements()) {
            execute(testDataSource, sqlStatement);
        }
        return testDataSource;
    }

    /** The issue use case wired to the real adapters, at DESK_TIME. */
    public static IssueItemUseCase issueItemUseCase(DataSource testDataSource, BeforeWriteHook beforeWriteHook) {
        JdbcTransactions jdbcTransactions = new JdbcTransactions(testDataSource);
        return new IssueItemUseCase(new JdbcCatalogQueries(jdbcTransactions), new JdbcIssueRepository(jdbcTransactions),
                new JdbcStaffApprovalRepository(jdbcTransactions), jdbcTransactions, DESK_CLOCK, beforeWriteHook);
    }

    /**
     * Holds the caller until the other attempt also reaches this point, so both read the same state before
     * either writes. If the other attempt is blocked by a lock, it gives up after 3 seconds and goes on:
     * then the attempts are serialized by the database, which is what a lock is for.
     */
    public static BeforeWriteHook overlapWhenPossible(java.util.concurrent.CyclicBarrier bothAttempts) {
        return () -> {
            try {
                bothAttempts.await(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception serializedByLock) {
                // the other attempt waits on a lock: no overlap possible, continue
            }
        };
    }

    public static void addItem(DataSource testDataSource, String itemCode) {
        execute(testDataSource, "insert into item (code, model, needs_inspection) values (?, 'Laptop', false)", itemCode);
    }

    /** An issue that already exists: dueAt before DESK_TIME makes it overdue; returnedAt null keeps it active. */
    public static long addIssue(DataSource testDataSource, String itemCode, String studentId,
                                Instant dueAt, Instant returnedAt) {
        return count(testDataSource, """
                insert into issue (item_code, staff_id, student_id, issued_at, due_at, returned_at)
                values (?, 'staff-9', ?, ?, ?, ?) returning id""",
                itemCode, studentId, at(dueAt.minusSeconds(14 * 24 * 3600)), at(dueAt),
                returnedAt == null ? null : at(returnedAt));
    }

    public static long addApproval(DataSource testDataSource, String studentId, String itemCode,
                                   Instant expiresAt, Instant revokedAt) {
        return count(testDataSource, """
                insert into staff_approval (student_id, item_code, approved_by, approved_at, expires_at, revoked_at)
                values (?, ?, 'staff-9', ?, ?, ?) returning id""",
                studentId, itemCode, at(DESK_TIME.minusSeconds(3600)), at(expiresAt),
                revokedAt == null ? null : at(revokedAt));
    }

    private static OffsetDateTime at(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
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

    /** The issue table as text lines, to show the stored state in test output. */
    public static String issueTableState(DataSource testDataSource) {
        StringBuilder tableState = new StringBuilder("issue table:");
        try (Connection dbConnection = testDataSource.getConnection();
             PreparedStatement issueQuery = dbConnection.prepareStatement(
                     "select id, item_code, student_id, returned_at is not null as returned, approval_id from issue order by id");
             ResultSet issueRows = issueQuery.executeQuery()) {
            boolean anyRow = false;
            while (issueRows.next()) {
                anyRow = true;
                tableState.append(String.format("%n    id=%d item=%s student=%s returned=%b approval=%s",
                        issueRows.getLong("id"), issueRows.getString("item_code"), issueRows.getString("student_id"),
                        issueRows.getBoolean("returned"), issueRows.getObject("approval_id")));
            }
            if (!anyRow) {
                tableState.append(" (empty)");
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot read the issue table", failure);
        }
        return tableState.toString();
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
            if (params[paramIndex] == null) {
                sqlStatement.setNull(paramIndex + 1, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                sqlStatement.setObject(paramIndex + 1, params[paramIndex]);
            }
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
