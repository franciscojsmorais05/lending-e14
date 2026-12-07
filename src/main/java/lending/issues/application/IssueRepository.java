package lending.issues.application;

import java.util.Optional;

import lending.issues.domain.IssueCommand;

/** Persistence port of the issues module. */
public interface IssueRepository {

    boolean hasActiveIssue(String itemCode);

    /**
     * Records the issue only if the item has no active issue at the moment of writing.
     * Returns the new issue id, or empty when another active issue already exists.
     */
    Optional<Long> insertIfNoActiveIssue(IssueCommand issueCommand);
}
