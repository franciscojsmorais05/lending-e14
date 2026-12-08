package lending.issues.domain;

import java.time.Instant;
import java.util.Optional;

/** The issue row to record once the rule has allowed it. */
public record NewIssue(String itemCode, String staffId, String studentId,
                       Instant issuedAt, Instant dueAt, Optional<Long> approvalId) {
}
