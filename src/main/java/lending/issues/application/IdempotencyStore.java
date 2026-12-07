package lending.issues.application;

import java.util.Optional;

import lending.issues.domain.IssueResult;

/** Persistence port for idempotency keys. Must be called inside the same transaction as the issue. */
public interface IdempotencyStore {

    /**
     * Claims the key for this request. Returns empty if the key is new (claimed now), or the stored
     * request if the key was already used. If another transaction is claiming the same key at this
     * moment, this call waits until it finishes.
     */
    Optional<StoredRequest> claim(IdempotencyKey idempotencyKey, String requestFingerprint);

    /** Stores the result for a key claimed in this transaction. */
    void complete(IdempotencyKey idempotencyKey, IssueResult issueResult);
}
