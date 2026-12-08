# Session 11 — individual note: Francisco Morais

**My assumption:** an approval names exactly one student and one item (H0). An approval for E-15 cannot be used for E-14, and an approval for student-202 cannot be used by student-101.

**How I will check it:** ask the Lending Service how written approvals are filled in today, and whether a form can name more than one item. In code, `IssueRuleTest.approvalForE15CannotAuthorizeE14` and `approvalForAnotherStudentDoesNotCount` show the current behaviour. If the answer is "any item", only `StaffApproval.authorizes()` changes.

**Code I can explain:** `StaffApproval.authorizes()` and `IssueRule.approvalAllowingOverdue()`, and why the rule lives in the domain and not in `IssueController`.
