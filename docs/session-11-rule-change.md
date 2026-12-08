# Session 11 — Change a rule and refactor safely

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.
Notation: F = case fact, H = hypothesis, D = team decision.

## Rule change

Before (F): a student who holds an overdue item, meaning an item not returned after its due date, cannot borrow another item.
After (F): written staff approval allows the issue despite the overdue item. The case assumes an active E-14 reservation and an available E-14.

Working assumption to confirm (H0): one approval names exactly **one student and one item**. It cannot authorize another item or another student.

Hypotheses we propose:
- **H1, expiry:** an approval is valid for 24 hours after it is given. At its `expires_at` it is already invalid.
- **H2, revocation:** staff can revoke an approval at any time before it is used. A revoked approval never authorizes an issue. Revoking it after the issue does not cancel the issue.
- **H3, loan period:** an issue is due 14 days after it is made, which is what makes an item overdue.
- **H4, reuse:** within its 24 hours, an approval is not consumed by the first issue. Only one active issue of E-14 can exist anyway.

Stakeholder questions for the Lending Service:
1. Is an approval always for one item, or can staff approve "any item" for a student?
2. How long should an approval stay valid, and who may revoke it?
3. Is an approval used up by the first issue, or can it be reused after E-14 is returned?
4. Should an overdue item block every item, or only items of the same model?

## 1. Cases

The starting state for every case: student-101 holds E-09, due yesterday, so it is overdue. E-14 and E-15 are available. The desk time is 10 Dec 2026, 10:00 UTC.

| # | Prior state | Command | Result the user sees | Resulting state |
|---|---|---|---|---|
| 1 | Approval A1 for student-101 + E-14, valid until tomorrow | issue E-14 to student-101 | `201 Created`, issue id | 1 active E-14 issue, `approval_id = A1` |
| 2 | No approval | issue E-14 to student-101 | `409`, `reason: STUDENT_HAS_OVERDUE_ITEM` (old refusal) | no E-14 issue |
| 3 | Approval for student-101 + **E-15** | issue E-14 to student-101 | `409`, `STUDENT_HAS_OVERDUE_ITEM`: the approval does not cover E-14 | no E-14 issue |
| 4 | Approval for E-14 **revoked** 10 minutes ago (H2) | issue E-14 to student-101 | `409`, `STUDENT_HAS_OVERDUE_ITEM` | no E-14 issue |
| 5 | Approval for E-14 **expired** 1 second ago (H1) | issue E-14 to student-101 | `409`, `STUDENT_HAS_OVERDUE_ITEM` | no E-14 issue |
| 6 | Approval for **student-202** + E-14 | issue E-14 to student-101 | `409`, `STUDENT_HAS_OVERDUE_ITEM` | no E-14 issue |
| 7 | A1 valid; two desks issue E-14 to student-101 **at the same moment** | 2 × issue E-14 | one `201`, one `409 ALREADY_ISSUED` | exactly 1 E-14 issue |

Where the rule is decided: `IssueRule.whyItCannotBeLent()` and `IssueRule.approvalAllowingOverdue()`, which use `StaffApproval.authorizes()`. These are plain Java in `lending.issues.domain`. The use case only gathers the facts into a `LendingSituation`.

Concurrency: the approvals of the student are read `FOR SHARE` in the same transaction. A revocation at the same moment waits until the issue commits, so it cannot slip in between the check and the insert. A second issue of E-14 is still stopped by the session 8 index `one_active_issue_per_item`.

## 2. Refactoring separate from behaviour change, and their order

| Tag | Commit | Kind | Tests |
|---|---|---|---|
| `s11-refactor` | Introduce Parameter Object: `IssueRule.whyItCannotBeLent(Optional<ItemView>, boolean)` becomes `whyItCannotBeLent(LendingSituation)` (Fowler, *Refactoring*) | refactoring only | all existing tests pass, same results |
| `s11-red` | Student, due date and approvals reach the rule. The existing library rule "overdue item → refused" is added, because the slice had not modelled loans yet. New tests are added. | prerequisite + tests | the approval tests **fail** |
| `s11-green` | `IssueRule` accepts a valid approval; the use case records which one was used: 2 files, +14/−2 lines | behaviour change | all pass |

Why this order: the refactoring comes first, with every test green, so it cannot hide a behaviour change. The behaviour change then becomes a small diff that the failing tests explain.

## 3. Tests, run command and output

- Fails before and passes after: `IssueRuleTest.validApprovalForStudentAndE14LetsOverdueStudentBorrowE14` and `OverdueApprovalTest.validApprovalIssuesE14AndRecordsWhichApprovalWasUsed`.
- Old-refusal regression: `IssueRuleTest.overdueStudentWithoutApprovalIsRefused` and `OverdueApprovalTest.overdueStudentWithoutApprovalIsStillRefused`.
- Database-state concurrency: `OverdueApprovalTest.twoConcurrentApprovedIssuesOfE14CreateAtMostOneIssue`.

```
mvn -Dtest=IssueRuleTest,OverdueApprovalTest test
```

Recorded run on 8 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. Full logs are in `docs/evidence/`.

- `s11-refactor`: `mvn test` gives `Tests run: 25, Failures: 0`, the same 25 tests as `s10-green`. The refactoring changed no behaviour.
- `s11-red`: 3 failures, all on the approval exception:
  - `validApprovalForStudentAndE14LetsOverdueStudentBorrowE14`: `expected: <Optional.empty> but was: <Optional[STUDENT_HAS_OVERDUE_ITEM]>`
  - `validApprovalIssuesE14AndRecordsWhichApprovalWasUsed`: expected `Issued`, got `Refused`
  - `twoConcurrentApprovedIssuesOfE14CreateAtMostOneIssue`: both desks refused, so `expected: <1> but was: <0>`
  
  The old-refusal regression tests passed.
- `s11-green`: `Tests run: 40, Failures: 0`. Stored state printed by the tests:
  - `[valid approval] E-14 issue rows=1, active E-14 issues=1, E-14 issues with approval=1`
  - `[no approval] E-14 issue rows=0, active E-14 issues=0`
  - `[concurrent approved issues] E-14 issue rows=1, active E-14 issues=1, E-14 issues with approval=1`

All tests ran, so there is no missing database evidence.

## 4. Artifact decisions

- **OpenAPI: update.** The request now carries `studentId`, and `409` can now carry `reason: STUDENT_HAS_OVERDUE_ITEM`. Before this session there was no OpenAPI file; the contract was the table in ADR 002. The file is added in session 12, `docs/api/lending-issues-openapi.yaml`.
- **C4: no change.** There is no new person, external system or container. Approvals are stored in the same database and checked in the same backend.
- **ADR: no new ADR.** ADR 001, a modular application, and ADR 002, retries, still hold. Locking the approvals `FOR SHARE` is a local implementation choice, explained in this note.
- **Checked log entry.** `OverdueApprovalTest.operationLogEntryHasNoPersonalData` captures the line and asserts that it contains no student or staff id. There is no token in the system to log.

Checked log entry, from the `s11-green` run:

```
issue operation=intent-approved-e14 attempt=1 item=E-14 outcome=fresh:issued#2
```

It holds the operation id, the attempt, the item and the outcome. It has no student id, staff id or token.

## AI record

AI was used for Java syntax, the test scaffolding and the refactoring step. Accepted: refactor with Introduce Parameter Object before the behaviour change, so the rule's parameter list did not grow. Not adopted: making the approval single-use with an `UPDATE`, because the case does not say so. It stays as hypothesis H4 and stakeholder question 3. `OverdueApprovalTest` checks the result.
