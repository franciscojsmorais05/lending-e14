# Session 12 — individual note: Francisco Morais

**A decision I can defend:** the staff approval rule lives in `IssueRule` and `StaffApproval`, in the domain, and not in the controller. It is tested without Spring and without a database (`IssueRuleTest`), and the HTTP layer only translates the refusal into `409`.

**A limitation not yet resolved:** whether an approval is used up by the first issue (H4). Today it can be used again within its 24 hours after E-14 is returned; we need the Lending Service's answer.
