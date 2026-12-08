# Session 11 — individual note: José Pinheiro

**My assumption:** an approval expires 24 hours after it is given (H1), and at its `expires_at` it is already invalid.

**How I will check it:** ask the process owner how long a written approval stays valid in practice. The boundary is tested by `IssueRuleTest.approvalExpiringAtDeskTimeIsInvalid` and `OverdueApprovalTest.expiredApprovalIsRefused`. Both run at a fixed desk time, so the result does not depend on when the test runs.

**Code I can explain:** the `decidedAt.isBefore(expiresAt)` check in `StaffApproval`, the fixed `Clock` passed to `IssueItemUseCase`, and the `FOR SHARE` query in `JdbcStaffApprovalRepository`.
