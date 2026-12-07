package lending.issues.infra;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Types;
import java.util.Optional;

import lending.issues.application.IdempotencyKey;
import lending.issues.application.IdempotencyStore;
import lending.issues.application.StoredRequest;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.jdbc.JdbcTransactions;

/** JDBC adapter of the idempotency port (table idempotency_record). */
public final class JdbcIdempotencyStore implements IdempotencyStore {

    // The primary key on idem_key makes a second claim of the same key wait for the first
    // transaction; after it commits, this insert does nothing and we read the stored row.
    private static final String CLAIM = """
            insert into idempotency_record (idem_key, request_fingerprint) values (?, ?)
            on conflict (idem_key) do nothing""";

    private static final String READ = """
            select request_fingerprint, outcome, issue_id, item_code, refusal_reason
            from idempotency_record where idem_key = ?""";

    private static final String COMPLETE = """
            update idempotency_record
            set outcome = ?, issue_id = ?, item_code = ?, refusal_reason = ?
            where idem_key = ?""";

    private final JdbcTransactions jdbcTransactions;

    public JdbcIdempotencyStore(JdbcTransactions jdbcTransactions) {
        this.jdbcTransactions = jdbcTransactions;
    }

    @Override
    public Optional<StoredRequest> claim(IdempotencyKey idempotencyKey, String requestFingerprint) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement claimKeyStatement = dbConnection.prepareStatement(CLAIM)) {
                claimKeyStatement.setString(1, idempotencyKey.value());
                claimKeyStatement.setString(2, requestFingerprint);
                if (claimKeyStatement.executeUpdate() == 1) {
                    return Optional.<StoredRequest>empty();
                }
            }
            try (PreparedStatement readKeyStatement = dbConnection.prepareStatement(READ)) {
                readKeyStatement.setString(1, idempotencyKey.value());
                try (ResultSet storedKeyRow = readKeyStatement.executeQuery()) {
                    if (!storedKeyRow.next()) {
                        throw new IllegalStateException("Key conflict but no stored row: " + idempotencyKey.value());
                    }
                    return Optional.of(new StoredRequest(storedKeyRow.getString("request_fingerprint"), toIssueResult(storedKeyRow)));
                }
            }
        });
    }

    @Override
    public void complete(IdempotencyKey idempotencyKey, IssueResult issueResult) {
        jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement completeKeyStatement = dbConnection.prepareStatement(COMPLETE)) {
                if (issueResult instanceof IssueResult.Issued issued) {
                    completeKeyStatement.setString(1, "ISSUED");
                    completeKeyStatement.setLong(2, issued.issueId());
                    completeKeyStatement.setString(3, issued.itemCode());
                    completeKeyStatement.setNull(4, Types.VARCHAR);
                } else {
                    completeKeyStatement.setString(1, "REFUSED");
                    completeKeyStatement.setNull(2, Types.BIGINT);
                    completeKeyStatement.setNull(3, Types.VARCHAR);
                    completeKeyStatement.setString(4, ((IssueResult.Refused) issueResult).reason().name());
                }
                completeKeyStatement.setString(5, idempotencyKey.value());
                if (completeKeyStatement.executeUpdate() != 1) {
                    throw new IllegalStateException("Key was not claimed in this transaction: " + idempotencyKey.value());
                }
                return null;
            }
        });
    }

    private static IssueResult toIssueResult(ResultSet storedKeyRow) throws java.sql.SQLException {
        String storedOutcome = storedKeyRow.getString("outcome");
        if ("ISSUED".equals(storedOutcome)) {
            return new IssueResult.Issued(storedKeyRow.getLong("issue_id"), storedKeyRow.getString("item_code"));
        }
        if ("REFUSED".equals(storedOutcome)) {
            return new IssueResult.Refused(RefusalReason.valueOf(storedKeyRow.getString("refusal_reason")));
        }
        // Cannot happen: claim and complete commit in the same transaction.
        throw new IllegalStateException("Stored key without a result: " + storedOutcome);
    }
}
