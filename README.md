# Lending System — E-14 vertical slice (sessions 8–13)

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

One slice of the Lending System from Session 6 (a modular application, ADR 001): issuing and returning
the physical item **E-14**. Java 17, plain JDBC, PostgreSQL, Spring Boot used only for wiring and HTTP.

## Requirements and versions

| Tool | Version used |
|---|---|
| JDK | 17 or newer (tested with 21) |
| Maven | 3.9.9 |
| Spring Boot | 3.3.5 |
| PostgreSQL | 16, started by Testcontainers 1.20.3 |
| ArchUnit | 1.3.0 |
| Docker | Docker Desktop running (tested with Engine 29.6.2) |

No local database is needed for the tests. With Docker Engine 29 or newer, create
`%USERPROFILE%\.docker-java.properties` with the line `api.version=1.44`, otherwise Testcontainers fails
with "Could not find a valid Docker environment" (status 400). The evidence script does this automatically.

## Run

```bash
mvn test                                        # all tests
mvn -Dtest=IssueRuleTest,ActiveIssueLimitTest test  # session 13: limit of two active issues
mvn -Dtest=DemoPathsTest test                   # session 12: success, refusal, safe retry, with stored state
mvn -Dtest=IssueRuleTest,OverdueApprovalTest test   # session 11
mvn -Dtest=LostResponseRetryTest test           # session 10
mvn -Dtest=ModuleBoundaryTest,WiringTest test   # session 9
mvn -Dtest=IssueE14RaceTest test                # session 8
```

All red/green runs in one go, on Windows PowerShell, with logs saved next to the repository in `lending-e14-evidence\`:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-red-green-evidence.ps1
```

Run the application (optional):

```bash
docker compose up -d                            # PostgreSQL on localhost:5432 (compose.yaml)
mvn spring-boot:run
curl -i -X POST localhost:8080/issues -H "Content-Type: application/json" \
     -H "Idempotency-Key: intent-001" -H "X-Attempt: 1" \
     -d '{"itemCode":"E-14","staffId":"staff-1","studentId":"student-101"}'
curl -i -X POST localhost:8080/issues/1/return
```

## Where things are

| What | Where |
|---|---|
| Active-issue limit and its lock | `IssueRule.studentMayTakeAnotherIssue`, `JdbcIssueRepository.lockIssuesOfStudent` |
| Issue rules R1–R5 | `lending.issues.domain.IssueRule`, `StaffApproval` (plain Java) |
| One active issue per item | `db/lending-schema.sql` → index `one_active_issue_per_item`; `JdbcIssueRepository.INSERT_ISSUE` |
| Staff approvals, locked `FOR SHARE` | `JdbcStaffApprovalRepository` |
| Catalog public contract | `lending.catalog.CatalogQueries`, `ItemView` |
| Wiring by constructor | `lending.config.LendingConfiguration` |
| Idempotency, transaction boundary | `IdempotentIssue`, `JdbcIdempotencyStore`, table `idempotency_record` |
| HTTP | `IssueController` (`POST /issues`), `IssueReturnController` (`POST /issues/{issueId}/return`) |

## Evidence: git tags

| Tag | Expected |
|---|---|
| `s8-red` / `s8-green` | `IssueE14RaceTest` fails, with 2 active issues / passes |
| `s9-red` / `s9-green` | `ModuleBoundaryTest` fails, because issues use catalog internals / passes |
| `s10-red` / `s10-green` | `LostResponseRetryTest` fails, because the retry is not replayed / passes |
| `s11-refactor` | refactoring only: all tests pass |
| `s11-red` / `s11-green` | `IssueRuleTest` and `OverdueApprovalTest` fail on the approval cases / pass |
| `s12` | final package: all tests pass, `DemoPathsTest` prints the three paths |
| `s13-red` / `s13-unlocked` / `s13-green` | limit tests fail / concurrency fails without the lock / pass |

## Documents

- `docs/session-08-design-note.md`, `session-09-boundary-note.md`, `session-10-adr-002-retries.md`
- `docs/session-11-rule-change.md`: cases, hypotheses, refactoring order, artifact decisions
- `docs/session-12-final-package.md`: demo paths, artifacts, review comment, new class rule
- `docs/session-13-active-issue-limit.md`: prediction table, lock choice, mutation trial, retry checks
- `docs/architecture-c4.md`, `docs/adr-001-one-modular-application.md`, `docs/api/lending-issues-openapi.yaml`, `docs/lending-rules.md`
- `docs/individual-notes/`: one note per member for sessions 11 and 12
- `docs/in-class-prep.md`: possible in-class variants and where to look
- `docs/evidence/`: recorded test runs
