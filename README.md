# Lending System — E-14 vertical slice (sessions 8–10)

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

One small slice of the Lending System from Session 6 (a modular application, ADR 001): issuing the
physical item **E-14**. Java 17, plain JDBC, PostgreSQL, Spring Boot used only for wiring and HTTP.

## Requirements

- JDK 17 or newer
- Maven 3.9+ (or IntelliJ IDEA with its bundled Maven)
- **Docker running** (Docker Desktop on Windows/macOS): the tests start PostgreSQL 16 with Testcontainers.
  No local database is needed to run the tests.

## Run

> Docker Engine 29 or newer: create `%USERPROFILE%\.docker-java.properties` (Linux/macOS: `~/.docker-java.properties`)
> with the line `api.version=1.44`, otherwise Testcontainers fails with "Could not find a valid Docker environment"
> (Status 400). `scripts/run-red-green-evidence.ps1` does this automatically.

```bash
mvn test                                   # all tests
mvn -Dtest=IssueE14RaceTest test           # session 8: race against real PostgreSQL
mvn -Dtest=ModuleBoundaryTest,WiringTest test   # session 9
mvn -Dtest=LostResponseRetryTest test      # session 10
```

Run the application (optional):

```bash
docker compose up -d                       # PostgreSQL on localhost:5432 (compose.yaml)
mvn spring-boot:run
curl -i -X POST localhost:8080/issues -H "Content-Type: application/json" \
     -H "Idempotency-Key: intent-001" -H "X-Attempt: 1" \
     -d '{"itemCode":"E-14","staffId":"staff-1"}'
```

## Where things are

| What | Where |
|---|---|
| Invariant protection (one active issue per item) | `src/main/resources/db/lending-schema.sql` → index `one_active_issue_per_item`; `JdbcIssueRepository.INSERT_ISSUE` |
| Session 5 rule `whyItCannotBeLent()` | `lending.issues.domain.IssueRule` (plain Java) |
| Conflict → result for the caller | `IssueItemUseCase` → `IssueResult.Refused(ALREADY_ISSUED)` → HTTP 409 in `IssueController` |
| Catalog public contract | `lending.catalog.CatalogQueries`, `ItemView` |
| Wiring (constructor injection) | `lending.config.LendingConfiguration` |
| Idempotency, transaction boundary | `IdempotentIssue`, `JdbcIdempotencyStore`, table `idempotency_record` |

## Evidence: git tags

Each session has a commit where the new test fails, then the fix:

| Tag | Expected |
|---|---|
| `s8-red` / `s8-green` | `IssueE14RaceTest` fails (2 active issues) / passes |
| `s9-red` / `s9-green` | `ModuleBoundaryTest` fails (issues use catalog internals) / passes |
| `s10-red` / `s10-green` | `LostResponseRetryTest` fails (retry not replayed) / passes |

```bash
git checkout s8-red && mvn -Dtest=IssueE14RaceTest test ; git checkout main
```

All six runs in one go (Windows PowerShell), logs saved next to the repository in `lending-e14-evidence\`:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-red-green-evidence.ps1
```

## Documents

- `docs/session-08-design-note.md`: contract, interleaving, mechanism, evidence
- `docs/session-09-boundary-note.md`: public contract, package sketch, test scopes, rejected boundary
- `docs/session-10-adr-002-retries.md`: four-case contract, transaction boundary, retry policy
- `docs/in-class-prep.md`: possible changes in the in-class checks and where to look
