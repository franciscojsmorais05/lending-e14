package lending.issues.application;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.shared.Transactions;

/**
 * Issue with an idempotency key. TRANSACTION BOUNDARY: claiming the key, the issue itself and the
 * stored result commit together in ONE transaction. Either all three exist after a crash or none does,
 * so a committed issue always has a result that can be replayed.
 */
public final class IdempotentIssue {

    private static final Logger ISSUE_LOG = System.getLogger(IdempotentIssue.class.getName());

    private final IssueItemUseCase issueItemUseCase;
    private final IdempotencyStore idempotencyStore;
    private final Transactions transactions;

    public IdempotentIssue(IssueItemUseCase issueItemUseCase, IdempotencyStore idempotencyStore, Transactions transactions) {
        this.issueItemUseCase = issueItemUseCase;
        this.idempotencyStore = idempotencyStore;
        this.transactions = transactions;
    }

    /**
     * @param attempt client's attempt number, only for the log: it never changes the decision
     */
    public IdempotentOutcome issue(IdempotencyKey idempotencyKey, int attemptNumber, IssueCommand issueCommand) {
        try {
            // FIRST STEP (before the fix): the key is accepted and logged, but nothing is stored,
            // so a retry runs the use case again.
            IdempotentOutcome idempotentOutcome = transactions.inTransaction(
                    () -> new IdempotentOutcome.Fresh(issueItemUseCase.issue(issueCommand)));
            // No personal data: the operation id is the key; the staff id is not logged.
            ISSUE_LOG.log(Level.INFO, "issue operation={0} attempt={1} item={2} outcome={3}",
                    idempotencyKey.value(), attemptNumber, issueCommand.itemCode(), describeForLog(idempotentOutcome));
            return idempotentOutcome;
        } catch (RuntimeException failure) {
            ISSUE_LOG.log(Level.WARNING, "issue operation={0} attempt={1} item={2} failed={3}",
                    idempotencyKey.value(), attemptNumber, issueCommand.itemCode(), failure.getClass().getSimpleName());
            throw failure;
        }
    }

    private static String describeForLog(IdempotentOutcome idempotentOutcome) {
        if (idempotentOutcome instanceof IdempotentOutcome.Fresh fresh) {
            return "fresh:" + describeForLog(fresh.result());
        }
        if (idempotentOutcome instanceof IdempotentOutcome.Replayed replayed) {
            return "replayed:" + describeForLog(replayed.result());
        }
        return "key-reused-with-different-data";
    }

    private static String describeForLog(IssueResult issueResult) {
        if (issueResult instanceof IssueResult.Issued issued) {
            return "issued#" + issued.issueId();
        }
        return "refused:" + ((IssueResult.Refused) issueResult).reason();
    }
}
