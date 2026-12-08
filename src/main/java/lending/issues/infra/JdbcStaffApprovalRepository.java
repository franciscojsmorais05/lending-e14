package lending.issues.infra;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import lending.issues.application.StaffApprovalRepository;
import lending.issues.domain.StaffApproval;
import lending.shared.jdbc.JdbcTransactions;

/** JDBC adapter of the staff approval port (table staff_approval). */
public final class JdbcStaffApprovalRepository implements StaffApprovalRepository {

    // FOR SHARE: a concurrent revocation (an UPDATE of the same row) waits until this transaction ends.
    private static final String LOCK_APPROVALS_OF_STUDENT = """
            select id, student_id, item_code, expires_at, revoked_at
            from staff_approval where student_id = ? order by id for share""";

    private final JdbcTransactions jdbcTransactions;

    public JdbcStaffApprovalRepository(JdbcTransactions jdbcTransactions) {
        this.jdbcTransactions = jdbcTransactions;
    }

    @Override
    public List<StaffApproval> lockApprovalsOfStudent(String studentId) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement approvalStatement = dbConnection.prepareStatement(LOCK_APPROVALS_OF_STUDENT)) {
                approvalStatement.setString(1, studentId);
                try (ResultSet approvalRows = approvalStatement.executeQuery()) {
                    List<StaffApproval> studentApprovals = new ArrayList<>();
                    while (approvalRows.next()) {
                        OffsetDateTime revokedAt = approvalRows.getObject("revoked_at", OffsetDateTime.class);
                        studentApprovals.add(new StaffApproval(
                                approvalRows.getLong("id"),
                                approvalRows.getString("student_id"),
                                approvalRows.getString("item_code"),
                                approvalRows.getObject("expires_at", OffsetDateTime.class).toInstant(),
                                Optional.ofNullable(revokedAt).map(OffsetDateTime::toInstant)));
                    }
                    return studentApprovals;
                }
            }
        });
    }
}
