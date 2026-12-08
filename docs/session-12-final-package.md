# Session 12 — Final package and defence reflection

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

## 1. Run command, tool versions and demo paths

```
mvn test                              # everything, needs Docker running
mvn -Dtest=DemoPathsTest test         # the three demo paths with their stored state
```

Tested with JDK 21, Maven 3.9.9, Spring Boot 3.3.5, PostgreSQL 16 through Testcontainers 1.20.3, ArchUnit 1.3.0 and Docker Engine 29.6.2. Docker Engine 29 needs `api.version=1.44` in `%USERPROFILE%\.docker-java.properties`; `scripts/run-red-green-evidence.ps1` writes it.

`DemoPathsTest` goes through the HTTP adapter and prints the answer and the issue table after each path:

| Path | Request | Expected answer | Stored state |
|---|---|---|---|
| Success | E-14 for student-101, key `demo-success` | `201 Created` | 1 active E-14 issue |
| Refusal | E-14 for student-202 while it is out, key `demo-refusal` | `409`, `reason: ALREADY_ISSUED` | still 1 issue row: nothing written |
| Safe retry after lost response | key `demo-retry`; the first answer is lost, attempt 2 with the same key | `201`, `Idempotent-Replayed: true`, same body | 1 issue row, not 2 |

Recorded run on 8 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. Full logs are in `docs/evidence/`. `s12`: `mvn test` gives `Tests run: 45, Failures: 0`. Output of `DemoPathsTest`:

```
DEMO success: HTTP 201 CREATED, Idempotent-Replayed=false, body=IssueResponse[issueId=1, itemCode=E-14]
DEMO success: issue table:
    id=1 item=E-14 student=student-101 returned=false approval=null
DEMO refusal: HTTP 409 CONFLICT, Idempotent-Replayed=false, body=ProblemDetail[... status=409,
    detail='The item already has an active issue.', properties='{reason=ALREADY_ISSUED}']
DEMO refusal: issue table:
    id=1 item=E-14 student=student-101 returned=false approval=null
DEMO safe retry: HTTP 201 CREATED, Idempotent-Replayed=true, body=IssueResponse[issueId=1, itemCode=E-14]
DEMO safe retry: issue table:
    id=1 item=E-14 student=student-101 returned=false approval=null
```

Operation log of the safe retry: `operation=demo-retry attempt=1 … outcome=fresh:issued#1`, then `operation=demo-retry attempt=2 … outcome=replayed:issued#1`.

## 2. Current artifacts

| Artifact | File |
|---|---|
| C4 context and container | `docs/architecture-c4.md` |
| ADRs | `docs/adr-001-one-modular-application.md`, `docs/session-10-adr-002-retries.md` |
| Two-operation API contract | `docs/api/lending-issues-openapi.yaml`: `POST /issues`, `POST /issues/{issueId}/return` |
| Rule list and open questions | `docs/lending-rules.md` |

**Left unchanged on purpose: the C4 context diagram.** Sessions 8–12 added staff approvals, returns and idempotency, but all of them live inside the Lending System. No new person and no new external system appeared, so changing the context diagram would only add noise. The container diagram only gained the two endpoint names and the tables in the database box.

## 3. One review comment

No comment from another group was recorded at the demo, so we use a review comment made inside the team, by Francisco, after reading the code.

- **Location:** names across the code, for example `rs` in `JdbcCatalogQueries`, `a`, `b`, `api` and `retry` in `LostResponseRetryTest`, and the files `schema.sql` and `data.sql`.
- **Expected effect:** each name says what it holds in this project, so every member can follow the code in the oral check without guessing.
- **Decision:** accepted.
- **Evidence:** the names are now `itemRows`, `retryAttempt2`/`retryAttempt3`, `issuesEndpoint`, `retryAnswer`, `lending-schema.sql` and `e14-demo-data.sql`, and the whole test suite was run again after the change (session 10 evidence).

## 4. Response to the new class rule

We did not record the new rule given in class, so **it is not implemented** in this package and we cannot predict its outcome. The limit of two active issues per student, from the session 13 handout, is implemented separately, see `docs/session-13-active-issue-limit.md`.

## 5. Individual notes

See `docs/individual-notes/session-12-*.md`, one per member.

## AI record

AI helped organise this README and the package, and explained the Docker Engine 29 failure ("Could not find a valid Docker environment", status 400). Verified: setting `api.version=1.44` fixed it, as the next test run showed. Not adopted: removing the AI records from the notes, because the handouts ask for them.
