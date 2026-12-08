# Lending rules and open questions

Rules applied when an item is issued, in the order `IssueRule.whyItCannotBeLent()` checks them:

| # | Rule | Refusal | Since |
|---|---|---|---|
| R1 | The item must exist in the catalog. | `404 UNKNOWN_ITEM` | session 8 |
| R2 | An item marked "needs inspection" cannot be issued (Session 5 rule). | `409 NEEDS_INSPECTION` | session 8 |
| R3 | An item has at most one active issue. Protected by the partial unique index `one_active_issue_per_item`. | `409 ALREADY_ISSUED` | session 8 |
| R4 | A student with an overdue item cannot borrow, unless a valid written staff approval names that student and that item. | `409 STUDENT_HAS_OVERDUE_ITEM` | session 11 |
| R5 | A student has at most two active issues. Protected by a per-student advisory lock taken at the start of the issue transaction. | `409 ACTIVE_ISSUE_LIMIT_REACHED` | session 13 |
| R6 | The same idempotency key with the same data replays the first answer; with different data it is rejected. A new key is a new intent and goes through R1–R5 again. | `422` for reused key | session 10 |
| R7 | Returning an item twice is harmless: the second answer carries the first return time. | — | session 12 |

Hypotheses in force: H1 approval valid 24 h, H2 revoked approvals never authorize, H3 loan period 14 days, H4 approvals are not single-use (see `session-11-rule-change.md`).

## Open questions

1. Is a written approval always for one item, and for how long is it valid? (H0, H1)
2. Is an approval used up by the first issue? (H4)
3. Should an overdue item block every item, or only items of the same model?
4. From Session 6: when a class status is unknown because the Planning Office does not answer, should a group request wait, keep the individual reservation, or follow another procedure?
5. Who may revoke an approval, and does revoking it after the issue change anything? (H2)
