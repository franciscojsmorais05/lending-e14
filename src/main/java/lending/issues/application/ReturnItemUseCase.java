package lending.issues.application;

import java.time.Clock;

import lending.issues.domain.ReturnResult;
import lending.shared.Transactions;

/**
 * Use case: the desk records that an item came back. Returning twice is harmless: the second call
 * answers with the first return time, so a client may safely repeat it after a lost response.
 */
public final class ReturnItemUseCase {

    private final IssueRepository issueRepository;
    private final Transactions transactions;
    private final Clock lendingClock;

    public ReturnItemUseCase(IssueRepository issueRepository, Transactions transactions, Clock lendingClock) {
        this.issueRepository = issueRepository;
        this.transactions = transactions;
        this.lendingClock = lendingClock;
    }

    public ReturnResult returnItem(long issueId) {
        return transactions.inTransaction(() -> issueRepository.markReturned(issueId, lendingClock.instant()));
    }
}
