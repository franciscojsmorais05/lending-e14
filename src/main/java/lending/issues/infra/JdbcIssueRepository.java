package lending.issues.infra;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lending.issues.application.IssueRepository;
import lending.issues.domain.NewIssue;
import lending.issues.domain.ReturnResult;
import lending.shared.jdbc.JdbcTransactions;

/** JDBC adapter of the issues persistence port (PostgreSQL). */
public final class JdbcIssueRepository implements IssueRepository {

    private static final String HAS_ACTIVE_ISSUE =
            "select exists (select 1 from issue where item_code = ? and returned_at is null)";

    /*
     * LIMIT PROTECTION. A transaction-level advisory lock keyed by the student: a second transaction for the
     * same student waits here until the first commits or rolls back, then counts again. Different students
     * do not wait for each other. 1013 is a fixed namespace for "issues of a student".
     */
    private static final String LOCK_ISSUES_OF_STUDENT = "select pg_advisory_xact_lock(1013, hashtext(?))";

    private static final String COUNT_ACTIVE_ISSUES_OF_STUDENT =
            "select count(*) from issue where student_id = ? and returned_at is null";

    private static final String STUDENT_HAS_OVERDUE_ISSUE = """
            select exists (select 1 from issue
                           where student_id = ? and returned_at is null and due_at < ?)""";

    /*
     * INVARIANT PROTECTION. The partial unique index one_active_issue_per_item (db/lending-schema.sql)
     * allows at most one row with returned_at IS NULL per item. If another transaction has already
     * inserted an active issue of the same item, PostgreSQL makes this insert wait for that
     * transaction; after it commits, the insert does nothing and returns no row. So the second
     * attempt gets an empty result (translated into Refused(ALREADY_ISSUED)), not an exception,
     * and its transaction is left clean: no partly recorded issue.
     */
    private static final String INSERT_ISSUE = """
            insert into issue (item_code, staff_id, student_id, issued_at, due_at, approval_id)
            values (?, ?, ?, ?, ?, ?)
            on conflict (item_code) where returned_at is null do nothing
            returning id""";

    private static final String MARK_RETURNED = """
            update issue set returned_at = ? where id = ? and returned_at is null
            returning item_code, returned_at""";

    private static final String FIND_RETURNED_ISSUE = "select item_code, returned_at from issue where id = ?";

    private final JdbcTransactions jdbcTransactions;

    public JdbcIssueRepository(JdbcTransactions jdbcTransactions) {
        this.jdbcTransactions = jdbcTransactions;
    }

    @Override
    public boolean hasActiveIssue(String itemCode) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement issueStatement = dbConnection.prepareStatement(HAS_ACTIVE_ISSUE)) {
                issueStatement.setString(1, itemCode);
                try (ResultSet issueRows = issueStatement.executeQuery()) {
                    issueRows.next();
                    return issueRows.getBoolean(1);
                }
            }
        });
    }

    @Override
    public void lockIssuesOfStudent(String studentId) {
        jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement lockStatement = dbConnection.prepareStatement(LOCK_ISSUES_OF_STUDENT)) {
                lockStatement.setString(1, studentId);
                lockStatement.executeQuery().close();
                return null;
            }
        });
    }

    @Override
    public int countActiveIssuesOfStudent(String studentId) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement countStatement = dbConnection.prepareStatement(COUNT_ACTIVE_ISSUES_OF_STUDENT)) {
                countStatement.setString(1, studentId);
                try (ResultSet activeIssueCount = countStatement.executeQuery()) {
                    activeIssueCount.next();
                    return activeIssueCount.getInt(1);
                }
            }
        });
    }

    @Override
    public boolean studentHasOverdueIssue(String studentId, Instant decidedAt) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement overdueStatement = dbConnection.prepareStatement(STUDENT_HAS_OVERDUE_ISSUE)) {
                overdueStatement.setString(1, studentId);
                overdueStatement.setObject(2, asTimestamp(decidedAt));
                try (ResultSet overdueRow = overdueStatement.executeQuery()) {
                    overdueRow.next();
                    return overdueRow.getBoolean(1);
                }
            }
        });
    }

    @Override
    public Optional<Long> insertIfNoActiveIssue(NewIssue newIssue) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement issueStatement = dbConnection.prepareStatement(INSERT_ISSUE)) {
                issueStatement.setString(1, newIssue.itemCode());
                issueStatement.setString(2, newIssue.staffId());
                issueStatement.setString(3, newIssue.studentId());
                issueStatement.setObject(4, asTimestamp(newIssue.issuedAt()));
                issueStatement.setObject(5, asTimestamp(newIssue.dueAt()));
                if (newIssue.approvalId().isPresent()) {
                    issueStatement.setLong(6, newIssue.approvalId().get());
                } else {
                    issueStatement.setNull(6, Types.BIGINT);
                }
                try (ResultSet issueRows = issueStatement.executeQuery()) {
                    return issueRows.next() ? Optional.of(issueRows.getLong(1)) : Optional.<Long>empty();
                }
            }
        });
    }

    @Override
    public ReturnResult markReturned(long issueId, Instant returnedAt) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement returnStatement = dbConnection.prepareStatement(MARK_RETURNED)) {
                returnStatement.setObject(1, asTimestamp(returnedAt));
                returnStatement.setLong(2, issueId);
                try (ResultSet returnedRow = returnStatement.executeQuery()) {
                    if (returnedRow.next()) {
                        return new ReturnResult.Returned(issueId, returnedRow.getString("item_code"),
                                returnedRow.getObject("returned_at", OffsetDateTime.class).toInstant(), false);
                    }
                }
            }
            try (PreparedStatement findStatement = dbConnection.prepareStatement(FIND_RETURNED_ISSUE)) {
                findStatement.setLong(1, issueId);
                try (ResultSet earlierReturnRow = findStatement.executeQuery()) {
                    if (!earlierReturnRow.next()) {
                        return new ReturnResult.UnknownIssue(issueId);
                    }
                    return new ReturnResult.Returned(issueId, earlierReturnRow.getString("item_code"),
                            earlierReturnRow.getObject("returned_at", OffsetDateTime.class).toInstant(), true);
                }
            }
        });
    }

    private static OffsetDateTime asTimestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
