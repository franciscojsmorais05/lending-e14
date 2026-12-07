# Session 9 — Spring connects modules; the rule stays in the domain

Team: Óscar Gonçalves, José Pinheiro, Francisco Morais.

## 1. Boundary: the catalog's public contract

The issues module needs one thing from the catalog: whether E-14 exists and whether it needs inspection.

| Public, so issues may use it | Internal, so issues must not import it |
|---|---|
| `lending.catalog.CatalogQueries` → `Optional<ItemView> findItem(String itemCode)` | `lending.catalog.internal.JdbcCatalogQueries` (adapter, SQL) |
| `lending.catalog.ItemView(code, model, needsInspection)` | `lending.catalog.internal.ItemRow` (row of the `item` table) |

The catalog owns the item and its state. Issues own the loans: the `issue` table and the "one active issue" index. Why the import is forbidden: `ItemRow` and `JdbcCatalogQueries` describe how the catalog stores items today. If issues used them, any change to the catalog's storage, such as a new column, a different table or a REST service, would break the issues module.

**Verification:** `ModuleBoundaryTest` uses ArchUnit and reads the compiled main classes. It fails if:
- any class in `lending.issues..` depends on `lending.catalog.internal..`;
- any class in `lending.catalog..` depends on `lending.issues..`;
- `lending.issues.domain..` or `lending.issues.application..` depends on Spring, `java.sql`, `javax.sql` or `lending.shared.jdbc..`;
- the domain depends on application, infra or api.

## 2. Package sketch

```
lending
├── LendingApplication            @SpringBootApplication
├── config/LendingConfiguration   @Bean methods: the only place that connects adapters to ports
├── shared/                       Transactions (port), DataAccessFailure
│   └── jdbc/JdbcTransactions     JDBC transaction per thread
├── catalog/                      PUBLIC: CatalogQueries, ItemView
│   └── internal/                 PRIVATE: JdbcCatalogQueries, ItemRow
└── issues/
    ├── domain/                   IssueRule.whyItCannotBeLent(), IssueCommand, IssueResult, RefusalReason
    ├── application/              IssueItemUseCase, IssueRepository (port), BeforeWriteHook
    └── infra/                    JdbcIssueRepository (adapter, session 8 protection)
```

## 2a. Wiring

`LendingConfiguration` creates each object with its constructor (constructor injection) and passes it the port implementations: `CatalogQueries → JdbcCatalogQueries`, `IssueRepository → JdbcIssueRepository`, `Transactions → JdbcTransactions`. `IssueItemUseCase` and `IssueRule` have no annotations and do not extend Spring classes.

## 3. Two forms of evidence, and what each one does not show

| Test | What it shows | What it does NOT show |
|---|---|---|
| `IssueRuleTest`, `IssueItemUseCaseTest` (no Spring, no DB, `new`) | The rule works as plain Java: issued, refused when already issued, a write conflict becomes `ALREADY_ISSUED` | That Spring connects anything; real SQL; race safety (the fakes run on one thread) |
| `WiringTest` (`@SpringBootTest` + Testcontainers PostgreSQL) | Each port is connected to the chosen JDBC adapter, and the wired use case writes an issue to the real database | The details of the rule; what happens under concurrency |
| `ModuleBoundaryTest` (ArchUnit) | No forbidden dependency in the compiled code | That the behaviour is correct; dependencies created by reflection or SQL (ex: a query on the `item` table written inside issues) |
| `IssueE14RaceTest` (kept from session 8) | One active issue after two overlapping attempts | The Spring wiring (it builds the objects by hand) |

## 4. Change and compare

- `s9-red`: a "convenience" constructor `IssueItemUseCase(JdbcTransactions, IssueRepository)` builds `new JdbcCatalogQueries(jdbc)` itself. Everything compiles and `WiringTest` passes, but `ModuleBoundaryTest` fails on two rules: a dependency on catalog internals, and on JDBC from the application layer.
- `s9-green`: the constructor is removed. The use case receives `CatalogQueries` and Spring passes the adapter in `LendingConfiguration`.

```
git checkout s9-red   && mvn -q -Dtest=ModuleBoundaryTest test   # expected: FAIL
git checkout s9-green && mvn -q test                             # expected: all PASS
```
Recorded run on 7 Dec 2026 with JDK 21, Maven 3.9.9, Docker 29.6.2 and PostgreSQL 16 through Testcontainers. The full logs are in `docs/evidence/`, and `scripts/run-red-green-evidence.ps1` repeats the run.

- `s9-red`: `ModuleBoundaryTest`: `Tests run: 4, Failures: 2`. Rules violated: issues → `lending.catalog.internal..`, and issues application → `lending.shared.jdbc..`. `WiringTest` would still pass, which shows why the boundary needs its own test.
- `s9-green`: `mvn test`: `Tests run: 20, Failures: 0, Errors: 0` → BUILD SUCCESS. `WiringTest` started the Spring context in about 1 s against a real PostgreSQL.

**Why the boundary helps when catalog storage changes:** if the catalog moves `needs_inspection` to another table, or reads items from another service, only `catalog.internal` and one line in `LendingConfiguration` change. The issues module, its rule and its tests stay unchanged, because they only know `CatalogQueries` and `ItemView`.

## 5. A rejected boundary

We rejected letting issues read the `item` table directly with a join inside `JdbcIssueRepository`. It would save one query, but it would tie issues to the catalog's columns, and ArchUnit would not see it, because it is SQL and not a Java import. The cost we accept is two reads in the same transaction.

## AI record

AI drafted the Spring wiring and the ArchUnit rules. We accepted excluding test classes from the ArchUnit rules and rejected the generic names in the wiring. `ModuleBoundaryTest` and `WiringTest` check the result.
