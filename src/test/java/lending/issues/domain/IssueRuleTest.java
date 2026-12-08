package lending.issues.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import lending.catalog.ItemView;

/** Domain rule test: plain Java, no database, no Spring. Runs in milliseconds. */
class IssueRuleTest {

    private static final ItemView E14_AVAILABLE = new ItemView("E-14", "Laptop", false);
    private static final Instant DESK_TIME = Instant.parse("2026-12-10T10:00:00Z");
    private static final Instant TOMORROW = DESK_TIME.plusSeconds(24 * 3600);

    private static LendingSituation e14For101(Optional<ItemView> requestedItem, boolean itemAlreadyOut) {
        return new LendingSituation("student-101", "E-14", requestedItem, itemAlreadyOut, false, 0, List.of(), DESK_TIME);
    }

    private static LendingSituation e14ForOverdueStudent101(StaffApproval... studentApprovals) {
        return new LendingSituation("student-101", "E-14", Optional.of(E14_AVAILABLE), false, true, 1,
                List.of(studentApprovals), DESK_TIME);
    }

    private static StaffApproval approval(String studentId, String itemCode, Instant expiresAt, Instant revokedAt) {
        return new StaffApproval(7, studentId, itemCode, expiresAt, Optional.ofNullable(revokedAt));
    }

    @Test
    void availableItemCanBeLent() {
        assertEquals(Optional.empty(), IssueRule.whyItCannotBeLent(e14For101(Optional.of(E14_AVAILABLE), false)));
    }

    @Test
    void itemWithActiveIssueCannotBeLentAgain() {
        assertEquals(Optional.of(RefusalReason.ALREADY_ISSUED),
                IssueRule.whyItCannotBeLent(e14For101(Optional.of(E14_AVAILABLE), true)));
    }

    @Test
    void itemThatNeedsInspectionCannotBeLent() {
        ItemView e14NeedsInspection = new ItemView("E-14", "Laptop", true);
        assertEquals(Optional.of(RefusalReason.NEEDS_INSPECTION),
                IssueRule.whyItCannotBeLent(e14For101(Optional.of(e14NeedsInspection), false)));
    }

    @Test
    void unknownItemCannotBeLent() {
        assertEquals(Optional.of(RefusalReason.UNKNOWN_ITEM),
                IssueRule.whyItCannotBeLent(e14For101(Optional.empty(), false)));
    }

    // ---- Session 11: overdue item and written staff approval ----

    /** Old refusal, kept as a regression test. */
    @Test
    void overdueStudentWithoutApprovalIsRefused() {
        assertEquals(Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM),
                IssueRule.whyItCannotBeLent(e14ForOverdueStudent101()));
    }

    /** New behaviour: fails before the change, passes after it. */
    @Test
    void validApprovalForStudentAndE14LetsOverdueStudentBorrowE14() {
        LendingSituation approvedSituation = e14ForOverdueStudent101(approval("student-101", "E-14", TOMORROW, null));

        assertEquals(Optional.empty(), IssueRule.whyItCannotBeLent(approvedSituation));
    }

    @Test
    void approvalForE15CannotAuthorizeE14() {
        assertEquals(Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), IssueRule.whyItCannotBeLent(
                e14ForOverdueStudent101(approval("student-101", "E-15", TOMORROW, null))));
    }

    @Test
    void approvalForAnotherStudentDoesNotCount() {
        assertEquals(Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), IssueRule.whyItCannotBeLent(
                e14ForOverdueStudent101(approval("student-202", "E-14", TOMORROW, null))));
    }

    /** Boundary of H1: an approval that expires exactly now is no longer valid. */
    @Test
    void approvalExpiringAtDeskTimeIsInvalid() {
        assertEquals(Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), IssueRule.whyItCannotBeLent(
                e14ForOverdueStudent101(approval("student-101", "E-14", DESK_TIME, null))));
    }

    @Test
    void revokedApprovalIsInvalid() {
        assertEquals(Optional.of(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), IssueRule.whyItCannotBeLent(
                e14ForOverdueStudent101(approval("student-101", "E-14", TOMORROW, DESK_TIME.minusSeconds(60)))));
    }

    @Test
    void approvalDoesNotOverrideAnItemThatIsAlreadyOut() {
        LendingSituation e14AlreadyOut = new LendingSituation("student-101", "E-14", Optional.of(E14_AVAILABLE),
                true, true, 1, List.of(approval("student-101", "E-14", TOMORROW, null)), DESK_TIME);

        assertEquals(Optional.of(RefusalReason.ALREADY_ISSUED), IssueRule.whyItCannotBeLent(e14AlreadyOut));
    }

    // ---- Session 13: at most two active issues per student ----

    private static LendingSituation e14ForStudentWithActiveIssues(int studentActiveIssues) {
        return new LendingSituation("student-101", "E-14", Optional.of(E14_AVAILABLE), false, false,
                studentActiveIssues, List.of(), DESK_TIME);
    }

    @Test
    void studentWithNoActiveIssueMayBorrowE14() {
        assertEquals(Optional.empty(), IssueRule.whyItCannotBeLent(e14ForStudentWithActiveIssues(0)));
    }

    @Test
    void studentWithOneActiveIssueMayBorrowE14() {
        assertEquals(Optional.empty(), IssueRule.whyItCannotBeLent(e14ForStudentWithActiveIssues(1)));
    }

    /** Boundary: with two active issues the third is refused. Kills the "count <= 2" mutant. */
    @Test
    void thirdIssueIsRefusedForStudentWithTwoActiveIssues() {
        assertEquals(Optional.of(RefusalReason.ACTIVE_ISSUE_LIMIT_REACHED),
                IssueRule.whyItCannotBeLent(e14ForStudentWithActiveIssues(2)));
    }
}
