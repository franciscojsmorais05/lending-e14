package lending.issues.application;

import java.time.Instant;
import java.util.Optional;

import lending.issues.domain.NewIssue;
import lending.issues.domain.ReturnResult;

/** Persistence port of the issues module. */
public interface IssueRepository {

    boolean hasActiveIssue(String itemCode);

    /** Issues of the student that are not returned yet. */
    int countActiveIssuesOfStudent(String studentId);

    /** True if the student holds an item that is not returned and whose due date is before decidedAt. */
    boolean studentHasOverdueIssue(String studentId, Instant decidedAt);

    /**
     * Records the issue only if the item has no active issue at the moment of writing.
     * Returns the new issue id, or empty when another active issue already exists.
     */
    Optional<Long> insertIfNoActiveIssue(NewIssue newIssue);

    /** Closes the issue at returnedAt, or reports that it was already returned or does not exist. */
    ReturnResult markReturned(long issueId, java.time.Instant returnedAt);
}
