package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IssueItemUseCase;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/**
 * Integration test against a real PostgreSQL. Two staff members issue E-14 at the same time.
 * A barrier holds both transactions after they have read "available" and before either writes,
 * so the read-then-write gap is really exercised (two sequential calls would prove nothing).
 */
class IssueE14RaceTest {

    private DataSource e14Database;

    @BeforeEach
    void freshDatabaseWithE14Available() {
        e14Database = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.execute(e14Database,
                "insert into item (code, model, needs_inspection) values ('E-14', 'Laptop', false)");
    }

    @RepeatedTest(5)
    void twoOverlappingIssuesOfE14LeaveExactlyOneActiveIssue() throws Exception {
        CyclicBarrier bothHaveReadAvailable = new CyclicBarrier(2);
        AtomicInteger attemptsAtWriteStep = new AtomicInteger();
        BeforeWriteHook forceOverlap = () -> {
            attemptsAtWriteStep.incrementAndGet();
            try {
                bothHaveReadAvailable.await(10, TimeUnit.SECONDS);
            } catch (Exception barrierFailure) {
                throw new IllegalStateException("The two attempts did not overlap", barrierFailure);
            }
        };

        JdbcTransactions jdbcTransactions = new JdbcTransactions(e14Database);
        IssueItemUseCase issueE14UseCase = new IssueItemUseCase(
                new JdbcCatalogQueries(jdbcTransactions), new JdbcIssueRepository(jdbcTransactions), jdbcTransactions, forceOverlap);

        ExecutorService staffDesks = Executors.newFixedThreadPool(2);
        try {
            Future<IssueResult> staffOneAttempt = staffDesks.submit(() -> issueE14UseCase.issue(new IssueCommand("E-14", "staff-1")));
            Future<IssueResult> staffTwoAttempt = staffDesks.submit(() -> issueE14UseCase.issue(new IssueCommand("E-14", "staff-2")));
            List<IssueResult> bothResults = new ArrayList<>(List.of(
                    staffOneAttempt.get(20, TimeUnit.SECONDS), staffTwoAttempt.get(20, TimeUnit.SECONDS)));

            // The conflict really happened: both attempts saw E-14 as available.
            assertEquals(2, attemptsAtWriteStep.get(), "both attempts must reach the write step");

            // Both outcomes: exactly one issued, exactly one refused as already issued.
            long issuedCount = bothResults.stream().filter(attemptResult -> attemptResult instanceof IssueResult.Issued).count();
            assertEquals(1, issuedCount, "exactly one attempt must succeed, got " + bothResults);
            IssueResult refusedResult = bothResults.stream()
                    .filter(attemptResult -> attemptResult instanceof IssueResult.Refused).findFirst().orElseThrow();
            assertEquals(RefusalReason.ALREADY_ISSUED, assertInstanceOf(IssueResult.Refused.class, refusedResult).reason());

            // Final database state: one active issue and no partly recorded second issue.
            assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
            assertEquals(1, LendingTestDatabase.allIssueRows(e14Database));
        } finally {
            staffDesks.shutdownNow();
        }
    }
}
