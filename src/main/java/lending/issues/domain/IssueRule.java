package lending.issues.domain;

import java.time.Duration;
import java.util.Optional;

/**
 * Session 5 rule, kept as plain Java: no Spring, no database.
 * It answers on the data it is given. It cannot stop a race on its own, because the data
 * may change after it was read; the database index closes that gap (see JdbcIssueRepository).
 */
public final class IssueRule {

    /** H3: standard loan period, used to compute the due date. To confirm with the Lending Service. */
    public static final Duration STANDARD_LOAN_PERIOD = Duration.ofDays(14);

    /** Session 13 practice rule: a student may have at most two issues that are not returned. */
    public static final int MAX_ACTIVE_ISSUES_PER_STUDENT = 2;

    private IssueRule() {
    }

    public static Optional<RefusalReason> whyItCannotBeLent(LendingSituation lendingSituation) {
        if (lendingSituation.requestedItem().isEmpty()) {
            return Optional.of(RefusalReason.UNKNOWN_ITEM);
        }
        if (lendingSituation.requestedItem().get().needsInspection()) {
            return Optional.of(RefusalReason.NEEDS_INSPECTION);
        }
        if (lendingSituation.itemAlreadyOut()) {
            return Optional.of(RefusalReason.ALREADY_ISSUED);
        }
        if (lendingSituation.studentHasOverdueItem() && approvalAllowingOverdue(lendingSituation).isEmpty()) {
            return Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM);
        }
        if (!studentMayTakeAnotherIssue(lendingSituation.studentActiveIssues())) {
            return Optional.of(RefusalReason.ACTIVE_ISSUE_LIMIT_REACHED);
        }
        return Optional.empty();
    }

    /** The written staff approval that lets a student with an overdue item borrow this item, if any. */
    public static Optional<StaffApproval> approvalAllowingOverdue(LendingSituation lendingSituation) {
        if (!lendingSituation.studentHasOverdueItem()) {
            return Optional.empty();
        }
        return lendingSituation.studentApprovals().stream()
                .filter(staffApproval -> staffApproval.authorizes(
                        lendingSituation.studentId(), lendingSituation.itemCode(), lendingSituation.decidedAt()))
                .findFirst();
    }

    /** On its own this check is not enough: two requests can both read 1 and both insert (see the student lock). */
    public static boolean studentMayTakeAnotherIssue(int studentActiveIssues) {
        return studentActiveIssues < MAX_ACTIVE_ISSUES_PER_STUDENT;
    }
}
