package lending.issues.domain;

import java.time.Instant;
import java.util.Optional;

/**
 * Written staff approval to issue one item to one student despite an overdue item.
 * Working assumption to confirm: the approval names exactly one student and one item.
 */
public record StaffApproval(long approvalId, String studentId, String itemCode,
                            Instant expiresAt, Optional<Instant> revokedAt) {

    /**
     * H1: an approval is valid until expiresAt (we propose 24 hours after it is given).
     * H2: a revoked approval never authorizes an issue, whatever its expiry.
     */
    public boolean authorizes(String requestingStudentId, String requestedItemCode, Instant decidedAt) {
        return studentId.equals(requestingStudentId)
                && itemCode.equals(requestedItemCode)
                && revokedAt.isEmpty()
                && decidedAt.isBefore(expiresAt);
    }
}
