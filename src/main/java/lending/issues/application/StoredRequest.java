package lending.issues.application;

import lending.issues.domain.IssueResult;

/** What is kept for a key: the fingerprint of the request data and the result that was returned. */
public record StoredRequest(String fingerprint, IssueResult result) {
}
