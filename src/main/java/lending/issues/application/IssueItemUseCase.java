package lending.issues.application;

import java.util.Optional;

import lending.catalog.CatalogQueries;
import lending.catalog.ItemView;
import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.IssueRule;
import lending.issues.domain.RefusalReason;
import lending.shared.Transactions;
import lending.shared.jdbc.JdbcTransactions;

/** Use case: issue one physical item (E-14) to a borrower at the desk. */
public final class IssueItemUseCase {

    private final CatalogQueries catalogQueries;
    private final IssueRepository issueRepository;
    private final Transactions transactions;
    private final BeforeWriteHook beforeWriteHook;

    public IssueItemUseCase(CatalogQueries catalogQueries, IssueRepository issueRepository,
                            Transactions transactions, BeforeWriteHook beforeWriteHook) {
        this.catalogQueries = catalogQueries;
        this.issueRepository = issueRepository;
        this.transactions = transactions;
        this.beforeWriteHook = beforeWriteHook;
    }

    /** "Convenience" constructor: builds the catalog adapter itself instead of receiving the port. */
    public IssueItemUseCase(JdbcTransactions jdbcTransactions, IssueRepository issueRepository) {
        this(new JdbcCatalogQueries(jdbcTransactions), issueRepository, jdbcTransactions, BeforeWriteHook.NONE);
    }

    public IssueResult issue(IssueCommand issueCommand) {
        return transactions.inTransaction(() -> {
            Optional<ItemView> requestedItem = catalogQueries.findItem(issueCommand.itemCode());
            boolean itemAlreadyOut = requestedItem.isPresent() && issueRepository.hasActiveIssue(issueCommand.itemCode());

            Optional<RefusalReason> refusalReason = IssueRule.whyItCannotBeLent(requestedItem, itemAlreadyOut);
            if (refusalReason.isPresent()) {
                return new IssueResult.Refused(refusalReason.get());
            }

            // Reading "available" above does not reserve the item.
            beforeWriteHook.beforeWrite();

            return issueRepository.insertIfNoActiveIssue(issueCommand)
                    .<IssueResult>map(newIssueId -> new IssueResult.Issued(newIssueId, issueCommand.itemCode()))
                    .orElseGet(() -> new IssueResult.Refused(RefusalReason.ALREADY_ISSUED));
        });
    }
}
