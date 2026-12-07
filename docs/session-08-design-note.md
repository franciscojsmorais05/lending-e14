# Session 8 — The last item: design note

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.
Notation: F = case fact, H = hypothesis, D = team decision.

## 1. Contract before code

**Invariant (F):** at any moment, E-14 has at most one active issue, meaning an `issue` row with `returned_at IS NULL`.

**Outcomes when two staff members issue E-14 at the same time:**

| Attempt | Result returned to the caller | Database after the attempt |
|---|---|---|
| The first to commit | `Issued(issueId, "E-14")` | one new active issue row |
| The other one | `Refused(ALREADY_ISSUED)` | nothing written by this attempt |

**State after refusal (F):** the refused transaction leaves no row behind. The final check is exactly one active issue and one `issue` row in total.

**Assumption (H):** setting the "needs inspection" mark does not happen at the same moment as an issue of the same item. The read of `needs_inspection` is not locked, so if both happen together, the issue may still go through. The invariant we protect is only "no double issue".

**Choice (D):** plain **JDBC** (`java.sql`) with PostgreSQL, protected by a **partial unique index** and `INSERT … ON CONFLICT DO NOTHING`. Isolation is left at READ COMMITTED: the index, not the isolation level, protects the invariant.

## 2. Why the read is not enough: an interleaving

| Step | Staff 1 (tx A) | Staff 2 (tx B) |
|---|---|---|
| 1 | reads: E-14 has no active issue | |
| 2 | | reads: E-14 has no active issue |
| 3 | inserts issue (uncommitted) | |
| 4 | | inserts issue → **waits** for tx A on the index entry |
| 5 | commits → `Issued` | |
| 6 | | insert does nothing, no row returned → `Refused(ALREADY_ISSUED)` |

Without the index (tag `s8-red`), step 4 does not wait and both transactions commit, which gives two active issues. Both reads at steps 1 and 2 are true when they are made, so reading "available" does not reserve the item.

## 3. Where the protection is and how the refusal reaches the caller

- Protection: `db/lending-schema.sql` → index `one_active_issue_per_item ON issue(item_code) WHERE returned_at IS NULL`.
- Insert: `JdbcIssueRepository.INSERT_ISSUE` → `ON CONFLICT (item_code) WHERE returned_at IS NULL DO NOTHING RETURNING id`.
- Path of the refusal: no row returned → `Optional.empty()` → `IssueItemUseCase` maps it to `IssueResult.Refused(ALREADY_ISSUED)`. Because the conflict does not raise an exception, the transaction is not aborted and commits cleanly with nothing written.
- Port and adapter: the `IssueRepository` port belongs to the issues application layer; `JdbcIssueRepository` is the adapter; `IssueRule.whyItCannotBeLent()` (Session 5 rule) stays as plain Java.

## 4. Tests and evidence

- `IssueRuleTest`: tests the domain rule without a database.
- `IssueE14RaceTest`: tests two threads against a real PostgreSQL started with Testcontainers. A `CyclicBarrier` in the `BeforeWriteHook` holds both transactions until **both** have read "available", so the conflict really happens. The test asserts that both attempts reached the write step, then one `Issued` and one `Refused(ALREADY_ISSUED)`, then one active issue and one row in the database. It is repeated 5 times.
- Own edge case, `IssueAfterReturnTest`: E-14 returned and then issued again must succeed. This catches the defect of using a plain `UNIQUE(item_code)`, which would pass the race test but block E-14 forever after its first loan.

Evidence (copy the real output after running it):

```
git checkout s8-red   && mvn -q -Dtest=IssueE14RaceTest test   # expected: FAIL, "exactly one attempt must succeed"
git checkout s8-green && mvn -q -Dtest=IssueE14RaceTest test   # expected: PASS (5/5)
```

Recorded run on 7 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. The full logs are in `docs/evidence/`, and `scripts/run-red-green-evidence.ps1` repeats the run.

- `s8-red`: **FAIL in 5 of 5 repetitions**: `exactly one attempt must succeed, got [Issued[issueId=1, itemCode=E-14], Issued[issueId=2, itemCode=E-14]] ==> expected: <1> but was: <2>`. Two active issues of E-14 were committed.
- `s8-green`: `Tests run: 5, Failures: 0, Errors: 0` → BUILD SUCCESS. The check that both attempts reached the write step passed in every repetition, so the test really created the conflict.

## 5. AI record

AI was used for the scaffold and first drafts of the adapter and tests. We kept the partial unique index after checking it in PostgreSQL with two overlapping sessions, renamed the generic identifiers, and fixed the evidence script once our own run showed a false PASS. `IssueE14RaceTest` checks the mechanism.
