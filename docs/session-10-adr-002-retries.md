# ADR 002 — Retrying an E-14 issue after a lost response

Status: Proposed. Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

## Context

The client sends `POST /issues` and stops waiting after a timeout. The server may already have committed the issue. If the client sends the request again with no protection, the issue can be recorded twice, or the client can get a misleading `409` for its own loan.

## Contract: four cases

| Case | Answer | Database |
|---|---|---|
| 1. First attempt, key `K` | `201 Created`, `{issueId, itemCode}`, `Idempotent-Replayed: false` | 1 issue + record `K → Issued` |
| 2. Same request, same `K`, after a lost response | `201 Created`, **same** body, `Idempotent-Replayed: true` | unchanged: still 1 issue |
| 3. Same `K`, different data (ex: other staff id) | `422 Unprocessable Content`, problem detail "key reused" | unchanged |
| 4. New key `K2` for E-14, already issued | `409 Conflict`, `reason: ALREADY_ISSUED` | unchanged: the new key does not bypass the session 8 rule |

**Communication failure vs. business refusal:** a timeout, a lost connection or a `503` means "unknown outcome", so the client may retry with the **same** key. A `409`, `404` or `422` is a final answer from the server about the request: it is replayed as it was, and repeating it does not change it.

## Decision

1. **Transaction boundary (D):** one database transaction contains the key claim (`INSERT … ON CONFLICT (idem_key) DO NOTHING`), the issue (session 8 protection) and the stored result. They commit together, so a committed issue always has a replayable result, and if the server crashes before the commit, none of them exists. A refusal is also stored, so case 2 replays the first answer even if E-14 was returned in the meantime.
2. **Parallel retries (D):** the primary key on `idem_key` makes the second claim wait for the first transaction. When that commits, the second one reads the stored result and replays it, and `twoParallelRetriesUnderOneKeyCreateOneIssue` checks this.
3. **Retry policy for the client (D):**
   - Retry only on a timeout, a connection error or a `503`, always with the **same** key and data, and with `X-Attempt` increased.
   - Retry at most **3 times**, with exponential backoff and jitter (about 0.5 s, 1 s and 2 s), and stop after about 10 s in total. After that, show the staff member "outcome unknown, check E-14" instead of trying forever.
   - **Never retry `409`:** it is a business refusal, because E-14 is already issued or needs inspection. Repeating it gives the same answer and only adds load. A person has to decide what to do next.
   - Never retry `400`, `404` or `422`: the request itself is wrong. Never create a new key for a retry, because a new key means a new intent.
4. **Observability:** each request is logged as `operation=<key> attempt=<n> item=<code> outcome=<…>`. Staff ids and names are not logged.

## Consequences

- Plus: retries are safe, the database has exactly one issue per intent, and the logs show how many attempts one operation needed.
- Minus: one more table, and the records grow over time, so expiry after N days is future work. The fingerprint covers only `itemCode` and `staffId`.
- Extension, not done: an outbox, if the issue must later be published as an event to another system.

## What the client knows after a timeout

Only that it stopped waiting. It does **not** know whether the server committed: maybe the request never arrived, maybe it was refused, maybe E-14 was issued and only the answer was lost. A timeout rolls nothing back. The only safe way to find out is to repeat the same intent with the same key: the server then gives the agreed answer, and the database still has one issue.

## Evidence

```
git checkout s10-red   && mvn -q -Dtest=LostResponseRetryTest test   # expected: FAIL, retry gets Fresh(Refused) instead of Replayed(Issued)
git checkout s10-green && mvn -q test                                # expected: all PASS
```
Recorded run on 7 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. The full logs are in `docs/evidence/`, and `scripts/run-red-green-evidence.ps1` repeats the run.

- `s10-red`, with the key accepted but not stored: `LostResponseRetryTest`: 5 tests, **4 failures**. After the lost response, the retry was `Fresh` instead of `Replayed`. Changed data under the same key was accepted. Two parallel retries gave `Fresh(Issued)` + `Fresh(Refused ALREADY_ISSUED)`. Over HTTP, the retry got `409` instead of `201`. The "new key" test already passed: the session 8 rule blocks a second issue even without idempotency.
- `s10-green`: `mvn test`: `Tests run: 25, Failures: 0, Errors: 0`. Log trace, with no personal data:
  `operation=intent-parallel attempt=2 item=E-14 outcome=fresh:issued#1`
  `operation=intent-parallel attempt=3 item=E-14 outcome=replayed:issued#1`

## AI record

AI drafted the idempotency store and the failure test. We checked the key claim in PostgreSQL, kept "never retry 409" because the new-key test shows the answer cannot change, and rejected the generic names in the test. `LostResponseRetryTest` checks it.
