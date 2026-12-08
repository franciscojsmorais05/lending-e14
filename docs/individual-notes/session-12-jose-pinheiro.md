# Session 12 — individual note: José Pinheiro

**A decision I can defend:** the "one active issue per item" invariant is protected by a partial unique index and `INSERT … ON CONFLICT DO NOTHING`, not by reading "available" first. `IssueE14RaceTest` forces two transactions to overlap and shows that one is refused, with nothing half-written.

**A limitation not yet resolved:** the Web App and the Planning Office link from the C4 are not built, so "class status unknown" is only designed, not tested.
