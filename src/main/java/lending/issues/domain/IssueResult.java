package lending.issues.domain;

/** Result the caller receives: the item was issued, or the issue was refused with a reason. */
public sealed interface IssueResult {

    record Issued(long issueId, String itemCode) implements IssueResult {
    }

    record Refused(RefusalReason reason) implements IssueResult {
    }
}
