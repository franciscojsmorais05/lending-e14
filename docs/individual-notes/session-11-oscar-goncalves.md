# Session 11 — individual note: Óscar Gonçalves

**My assumption:** staff can revoke an approval before it is used, and revoking it after the issue does not cancel the issue (H2).

**How I will check it:** ask the Lending Service what should happen to an issue whose approval is revoked later. `OverdueApprovalTest.revokedApprovalIsRefusedAndWritesNothing` covers revocation before the issue. Because the approval is locked `FOR SHARE`, a revocation at the same moment waits until the issue commits.

**Code I can explain:** the concurrency test `twoConcurrentApprovedIssuesOfE14CreateAtMostOneIssue`, why the index from session 8 still decides which desk wins, and why the second desk gets `ALREADY_ISSUED`.
