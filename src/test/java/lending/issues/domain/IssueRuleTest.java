package lending.issues.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import lending.catalog.ItemView;

/** Domain rule test: plain Java, no database, no Spring. Runs in milliseconds. */
class IssueRuleTest {

    private static final ItemView E14_AVAILABLE = new ItemView("E-14", "Laptop", false);

    @Test
    void availableItemCanBeLent() {
        assertEquals(Optional.empty(), IssueRule.whyItCannotBeLent(new LendingSituation(Optional.of(E14_AVAILABLE), false)));
    }

    @Test
    void itemWithActiveIssueCannotBeLentAgain() {
        assertEquals(Optional.of(RefusalReason.ALREADY_ISSUED),
                IssueRule.whyItCannotBeLent(new LendingSituation(Optional.of(E14_AVAILABLE), true)));
    }

    @Test
    void itemThatNeedsInspectionCannotBeLent() {
        ItemView e14NeedsInspection = new ItemView("E-14", "Laptop", true);
        assertEquals(Optional.of(RefusalReason.NEEDS_INSPECTION),
                IssueRule.whyItCannotBeLent(new LendingSituation(Optional.of(e14NeedsInspection), false)));
    }

    @Test
    void unknownItemCannotBeLent() {
        assertEquals(Optional.of(RefusalReason.UNKNOWN_ITEM),
                IssueRule.whyItCannotBeLent(new LendingSituation(Optional.empty(), false)));
    }
}
