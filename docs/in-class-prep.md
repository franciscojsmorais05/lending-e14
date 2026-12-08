# In-class checks: where to look (no AI in class)

Each of us must be able to point to these without help.

**Where is the invariant protected?** In the database, not in Java: `lending-schema.sql`, index
`one_active_issue_per_item` (partial: `where returned_at is null`) plus `ON CONFLICT ... DO NOTHING`
in `JdbcIssueRepository`. `IssueRule` only gives the reason when the data it read already shows the problem.

## Session 8 variants

- *A second item of the same model (E-15).* The index is per `item_code`, so E-14 and E-15 can each have
  one active issue. New test: issue E-14 and E-15 at the same time → both `Issued`, 2 active issues.
  No code change.
- *Retry after a conflict.* The refused attempt wrote nothing, so a retry runs again and gets
  `ALREADY_ISSUED` again while E-14 is out. After E-14 is returned, a retry succeeds (see `IssueAfterReturnTest`).
- *What if we removed the index?* `s8-red`: both transactions commit and there are 2 active issues.

## Session 9 variants

- *Issues needs a new piece of catalog information (ex: item is withdrawn).* The public contract changes:
  add a field to `ItemView`, and fill it in `catalog.internal` (`ItemRow`, SQL). Add the rule in
  `IssueRule` with a test in `IssueRuleTest` (fast, no Spring). `LendingConfiguration` and `JdbcIssueRepository`
  stay unchanged. Issues still must not import `ItemRow`.
- *Which test catches a forbidden import?* `ModuleBoundaryTest` (see `s9-red`).
- *Which test shows the adapter is connected?* `WiringTest`.

## Session 10 variants

- *Two parallel retries under one key.* The primary key on `idem_key` makes the second claim wait,
  so one is `Fresh` and the other `Replayed`, with 1 issue. Test: `twoParallelRetriesUnderOneKeyCreateOneIssue`.
- *Same key, E-14 changed to E-15.* The fingerprint is different → `KeyReusedWithDifferentData` → 422, nothing written.
- *Server crashes before commit.* Nothing is stored (one transaction), so the retry with the same key
  is treated as new.
- *Why not retry 409?* It is a business answer, and repeating it gives the same answer.

## Session 11 variants

- *Revoked approval.* `StaffApproval.authorizes()` returns false, so the result is `409 STUDENT_HAS_OVERDUE_ITEM` and nothing is written. Test: `revokedApprovalIsRefusedAndWritesNothing`. A revocation at the same moment as the issue waits on the `FOR SHARE` lock.
- *Approval for another student.* The same refusal. Test: `approvalForAnotherStudentDoesNotCount`. Change location if the rule changes: `StaffApproval.authorizes()`.

## Session 13 variants

- *Changed limit, ex: 3.* Change `IssueRule.MAX_ACTIVE_ISSUES_PER_STUDENT`. The tests to change are the boundary tests (`thirdIssueIsRefused...` becomes "fourth") and the concurrency test, which then starts from count 2. The lock stays the same.
- *Issue cancellation.* A cancelled issue must stop counting as active. The count query `returned_at is null` would need `and cancelled_at is null`. New test: cancel one of two active issues, then a new issue succeeds.
- *Where is the limit protected?* `JdbcIssueRepository.lockIssuesOfStudent`, the first call in `IssueItemUseCase.issue()`.

