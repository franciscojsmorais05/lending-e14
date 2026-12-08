package lending.issues.domain;

import java.time.Instant;

/** Result of returning an item: returned now, already returned before, or no such issue. */
public sealed interface ReturnResult {

    record Returned(long issueId, String itemCode, Instant returnedAt, boolean alreadyReturned) implements ReturnResult {
    }

    record UnknownIssue(long issueId) implements ReturnResult {
    }
}
