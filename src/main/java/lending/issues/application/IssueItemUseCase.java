package lending.issues.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import lending.catalog.CatalogQueries;
import lending.catalog.ItemView;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.IssueRule;
import lending.issues.domain.LendingSituation;
import lending.issues.domain.NewIssue;
import lending.issues.domain.RefusalReason;
import lending.issues.domain.StaffApproval;
import lending.shared.Transactions;

/** Use case: issue one physical item (E-14) to a student at the desk. */
public final class IssueItemUseCase {

    private final CatalogQueries catalogQueries;
    private final IssueRepository issueRepository;
    private final StaffApprovalRepository staffApprovalRepository;
    private final Transactions transactions;
    private final Clock lendingClock;
    private final BeforeWriteHook beforeWriteHook;

    public IssueItemUseCase(CatalogQueries catalogQueries, IssueRepository issueRepository,
                            StaffApprovalRepository staffApprovalRepository, Transactions transactions,
                            Clock lendingClock, BeforeWriteHook beforeWriteHook) {
        this.catalogQueries = catalogQueries;
        this.issueRepository = issueRepository;
        this.staffApprovalRepository = staffApprovalRepository;
        this.transactions = transactions;
        this.lendingClock = lendingClock;
        this.beforeWriteHook = beforeWriteHook;
    }

    public IssueResult issue(IssueCommand issueCommand) {
        return transactions.inTransaction(() -> {
            // Session 13: serialize attempts of the same student, so "count < 2, then insert" holds.
            issueRepository.lockIssuesOfStudent(issueCommand.studentId());
            Instant decidedAt = lendingClock.instant();
            Optional<ItemView> requestedItem = catalogQueries.findItem(issueCommand.itemCode());
            boolean itemAlreadyOut = requestedItem.isPresent() && issueRepository.hasActiveIssue(issueCommand.itemCode());
            boolean studentHasOverdueItem = issueRepository.studentHasOverdueIssue(issueCommand.studentId(), decidedAt);
            int studentActiveIssues = issueRepository.countActiveIssuesOfStudent(issueCommand.studentId());
            List<StaffApproval> studentApprovals = studentHasOverdueItem
                    ? staffApprovalRepository.lockApprovalsOfStudent(issueCommand.studentId())
                    : List.of();

            LendingSituation lendingSituation = new LendingSituation(issueCommand.studentId(), issueCommand.itemCode(),
                    requestedItem, itemAlreadyOut, studentHasOverdueItem, studentActiveIssues, studentApprovals, decidedAt);
            Optional<RefusalReason> refusalReason = IssueRule.whyItCannotBeLent(lendingSituation);
            if (refusalReason.isPresent()) {
                return new IssueResult.Refused(refusalReason.get());
            }

            // Reading "available" above does not reserve the item.
            beforeWriteHook.beforeWrite();

            Optional<Long> usedApprovalId = IssueRule.approvalAllowingOverdue(lendingSituation)
                    .map(StaffApproval::approvalId);
            NewIssue newIssue = new NewIssue(issueCommand.itemCode(), issueCommand.staffId(), issueCommand.studentId(),
                    decidedAt, decidedAt.plus(IssueRule.STANDARD_LOAN_PERIOD), usedApprovalId);
            return issueRepository.insertIfNoActiveIssue(newIssue)
                    .<IssueResult>map(newIssueId -> new IssueResult.Issued(newIssueId, issueCommand.itemCode()))
                    .orElseGet(() -> new IssueResult.Refused(RefusalReason.ALREADY_ISSUED));
        });
    }
}
