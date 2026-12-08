# Session 13 — Active-issue limit in working code

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

Practice rule (F): a student may have at most **two active issues**, meaning issues not yet returned. E-14 and E-15 are available and every other issue condition holds. In our project the "student" of the handout is the `studentId` of an issue, so no mapping is needed.

## 1. Prediction table, for an E-14 attempt by student-101

| Active issues before | Command | Predicted result | State after |
|---|---|---|---|
| 0 | issue E-14 | `201 Created` | 1 active issue |
| 1 (E-01) | issue E-14 | `201 Created` | 2 active issues |
| 2 (E-01, E-02) | issue E-14 | `409`, `reason: ACTIVE_ISSUE_LIMIT_REACHED` | still 2, E-14 not issued |
| 1 (E-01) | E-14 and E-15 **at the same moment** | one `201`, one `409 ACTIVE_ISSUE_LIMIT_REACHED` | exactly 2 |

## 2. Code: rule, protection and API refusal

- **Rule, in the domain:** `IssueRule.studentMayTakeAnotherIssue(count)` returns `count < MAX_ACTIVE_ISSUES_PER_STUDENT`, with the limit set to 2. `whyItCannotBeLent()` uses it after the overdue check.
- **Protection, in PostgreSQL:** the first statement of every issue transaction is `select pg_advisory_xact_lock(1013, hashtext(studentId))` (`JdbcIssueRepository.lockIssuesOfStudent`). A second transaction for the same student waits there until the first ends. It then reads the new count, so "count < 2, then insert" can no longer interleave. Different students never wait for each other. The lock is released automatically at commit or rollback.
- **Why this protection (D):** a plain `count < 2` followed by an insert lets two transactions both read 1. Tag `s13-unlocked` shows exactly that. We considered a counter row per student with `CHECK (active_issues <= 2)`. It is stronger, because the database itself refuses a third issue, but it duplicates state that must be kept equal to the issue table on every issue and return. Our `issue` table already holds the truth, so serializing per student is simpler. The cost is that every code path that inserts issues must go through `IssueItemUseCase`.
- **API refusal:** `409`, problem detail with `reason: ACTIVE_ISSUE_LIMIT_REACHED`, the same shape as the other business refusals.

## 3. Boundary and concurrency tests

- Boundary: `ActiveIssueLimitTest.thirdIssueIsRefusedAndCountStaysTwo` and `IssueRuleTest.thirdIssueIsRefusedForStudentWithTwoActiveIssues`.
- Concurrency: `ActiveIssueLimitTest.fromOneActiveIssueTwoConcurrentAttemptsCreateAtMostOneNewIssue`. Both attempts are submitted together and held at a barrier after the rule if they get there. With the lock, the second attempt never gets there: it waits on the student lock, and the barrier gives up after 3 s.

```
mvn -Dtest=IssueRuleTest,ActiveIssueLimitTest test
```

| Tag | What it contains | Expected |
|---|---|---|
| `s13-red` | count passed to the rule, no limit | boundary and concurrency tests fail |
| `s13-unlocked` | `count < 2` in the domain, no lock | boundary passes, **concurrency fails: 3 active issues** |
| `s13-green` | + student lock | all pass |

Recorded run on 8 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. Full logs are in `docs/evidence/`.

| Tag | Result | Stored count printed by the test |
|---|---|---|
| `s13-red` | FAIL: third issue `Issued[issueId=3]`, both concurrent attempts issued, new key issued E-15 | `[2 active] stored active issues=3`, `[2 concurrent from 1] stored=3` |
| `s13-unlocked` | boundary **passes**, concurrency **fails**: `exactly one new issue, got [Issued E-14, Issued E-15] ==> expected: <1> but was: <2>` | `[2 active] answer=Refused[ACTIVE_ISSUE_LIMIT_REACHED], stored=2` but `[2 concurrent from 1] stored=3` |
| `s13-green` | `mvn test`: `Tests run: 54, Failures: 0` | `[0 active] stored=1`, `[1 active] stored=2`, `[2 active] Refused, stored=2`, `[2 concurrent from 1] answer=[Refused[ACTIVE_ISSUE_LIMIT_REACHED], Issued[E-15]], stored=2`, `[retry same key] Replayed, stored=2`, `[new key at limit] Refused, stored=2` |

## 4. Test-quality trial

The evidence script applies each mutation to `s13-green`, runs the tests and restores the file:

| Mutation | Test that must catch it |
|---|---|
| `studentActiveIssues < MAX_ACTIVE_ISSUES_PER_STUDENT` → `<=` | `IssueRuleTest.thirdIssueIsRefusedForStudentWithTwoActiveIssues` and `ActiveIssueLimitTest.thirdIssueIsRefusedAndCountStaysTwo` |
| remove the call to `lockIssuesOfStudent` | `ActiveIssueLimitTest.fromOneActiveIssueTwoConcurrentAttemptsCreateAtMostOneNewIssue` |

Result of the trial on our machine. Both mutants were killed, so no test had to be improved:

- `<` → `<=`: **killed**. `IssueRuleTest.thirdIssueIsRefusedForStudentWithTwoActiveIssues` failed (`expected: <Optional[ACTIVE_ISSUE_LIMIT_REACHED]> but was: <Optional.empty>`), and so did `ActiveIssueLimitTest.thirdIssueIsRefusedAndCountStaysTwo` (`Issued[issueId=3]`, stored count 3).
- Student lock removed: **killed** by `fromOneActiveIssueTwoConcurrentAttemptsCreateAtMostOneNewIssue` (both attempts issued, stored count 3). Every single-request test still passed. This shows that a one-request test cannot prove the limit holds.

## 5. Boundary and retry checks

- **Module boundary:** `ModuleBoundaryTest` (ArchUnit, session 9) still fails if anything in `lending.issues..` uses `lending.catalog.internal..`. The new code only uses `CatalogQueries` and `ItemView`.
- **Retry with the same key:** `ActiveIssueLimitTest.retryWithTheSameKeyCreatesNoExtraIssue`. The second attempt is `Replayed` and the count stays 2.
- **A new key cannot bypass the limit:** `ActiveIssueLimitTest.newKeyCannotBypassTheLimit`. A new key is a new intent: it goes through the rule and gets `ACTIVE_ISSUE_LIMIT_REACHED`.
- **Access token vs idempotency key:** an access token says *who* is calling. It is secret, it is checked by authentication outside this slice, and it is never logged. The `Idempotency-Key` says *which intent* a request belongs to. It is not secret, it is chosen by the client once per intent, and it is logged as the operation id. Sending the same token with a new key is a new intent. Sending the same key under another token would not make a second issue.

## 6. C4 and ADR impact

- **C4: unchanged.** The limit adds no person, system or container. It is one more rule in the issues module and one more lock in the same database.
- **ADR: unchanged.** ADR 001, a modular application, and ADR 002, retries, still hold. The choice between an advisory lock and a counter row is explained in section 2 above, because it does not change the architecture.

## AI record

AI helped with the JUnit setup for the concurrent test and critiqued the locking. Accepted: give the barrier a timeout, because with the lock the second attempt can never reach it. Without the timeout, the test would wait forever. Rejected as the main protection: the counter row with `CHECK`, for the duplicated-state reason in section 2. We ran the mutation trial on our own machine to see which test catches each mutant.
