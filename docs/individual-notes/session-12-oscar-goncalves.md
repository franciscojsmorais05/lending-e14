# Session 12 — individual note: Óscar Gonçalves

**A decision I can defend:** the idempotency key, the issue and the stored answer commit in one transaction. After a lost response, the retry with the same key replays the first answer and the database still has one issue (`DemoPathsTest`, `LostResponseRetryTest`).

**A limitation not yet resolved:** idempotency records are never deleted. They need an expiry, and we have not decided how long a client may still retry.
