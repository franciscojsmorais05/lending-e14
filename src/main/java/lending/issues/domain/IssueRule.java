package lending.issues.domain;

import java.util.Optional;

import lending.catalog.ItemView;

/**
 * Session 5 rule, kept as plain Java: no Spring, no database.
 * It answers on the data it is given. It cannot stop a race on its own, because the data
 * may change after it was read; the database index closes that gap (see JdbcIssueRepository).
 */
public final class IssueRule {

    private IssueRule() {
    }

    public static Optional<RefusalReason> whyItCannotBeLent(Optional<ItemView> requestedItem, boolean hasActiveIssue) {
        if (requestedItem.isEmpty()) {
            return Optional.of(RefusalReason.UNKNOWN_ITEM);
        }
        if (requestedItem.get().needsInspection()) {
            return Optional.of(RefusalReason.NEEDS_INSPECTION);
        }
        if (hasActiveIssue) {
            return Optional.of(RefusalReason.ALREADY_ISSUED);
        }
        return Optional.empty();
    }
}
