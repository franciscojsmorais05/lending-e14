package lending.issues.application;

import lending.issues.domain.IssueResult;

/** What the server answers for a request that carries an idempotency key. */
public sealed interface IdempotentOutcome {

    /** First time this key is seen: the result was decided now. */
    record Fresh(IssueResult result) implements IdempotentOutcome {
    }

    /** The key was already used with the same data: the stored result of the first attempt. */
    record Replayed(IssueResult result) implements IdempotentOutcome {
    }

    /** The key was already used with different data: nothing is done. */
    record KeyReusedWithDifferentData() implements IdempotentOutcome {
    }
}
