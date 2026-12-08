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
        if (lendingSituation.studentHasOverdueItem()) {
            return Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM);
        }
        return Optional.empty();
    }
}
