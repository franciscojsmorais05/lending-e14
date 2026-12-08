package lending.issues.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import lending.catalog.ItemView;

/** Everything the issue rule needs to know about one issue request, read in the same transaction. */
public record LendingSituation(String studentId, String itemCode, Optional<ItemView> requestedItem,
                               boolean itemAlreadyOut, boolean studentHasOverdueItem, int studentActiveIssues,
                               List<StaffApproval> studentApprovals, Instant decidedAt) {
}
