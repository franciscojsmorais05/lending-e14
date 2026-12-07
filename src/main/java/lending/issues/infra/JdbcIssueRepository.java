package lending.issues.infra;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;

import lending.issues.application.IssueRepository;
import lending.issues.domain.IssueCommand;
import lending.shared.jdbc.JdbcTransactions;

/** JDBC adapter of the issues persistence port (PostgreSQL). */
public final class JdbcIssueRepository implements IssueRepository {

    private static final String HAS_ACTIVE_ISSUE =
            "select exists (select 1 from issue where item_code = ? and returned_at is null)";

    // NAIVE VERSION (session 8, before the fix): plain insert, nothing stops a second active issue.
    private static final String INSERT_ISSUE =
            "insert into issue (item_code, staff_id) values (?, ?) returning id";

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
    public Optional<Long> insertIfNoActiveIssue(IssueCommand issueCommand) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement issueStatement = dbConnection.prepareStatement(INSERT_ISSUE)) {
                issueStatement.setString(1, issueCommand.itemCode());
                issueStatement.setString(2, issueCommand.staffId());
                try (ResultSet issueRows = issueStatement.executeQuery()) {
                    return issueRows.next() ? Optional.of(issueRows.getLong(1)) : Optional.<Long>empty();
                }
            }
        });
    }
}
