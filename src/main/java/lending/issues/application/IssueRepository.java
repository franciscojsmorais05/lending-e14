package lending.issues.application;

import java.time.Instant;
import java.util.Optional;

import lending.issues.domain.NewIssue;

/** Persistence port of the issues module. */
public interface IssueRepository {

    boolean hasActiveIssue(String itemCode);

    /** True if the student holds an item that is not returned and whose due date is before decidedAt. */
    boolean studentHasOverdueIssue(String studentId, Instant decidedAt);

    /**
     * Records the issue only if the item has no active issue at the moment of writing.
     * Returns the new issue id, or empty when another active issue already exists.
     */
    Optional<Long> insertIfNoActiveIssue(NewIssue newIssue);
}
