package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IdempotencyKey;
import lending.issues.application.IdempotentIssue;
import lending.issues.application.IdempotentOutcome;
import lending.issues.application.IssueItemUseCase;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/**
 * Session 13 against a real PostgreSQL: a student may have at most two active issues.
 * E-14 and E-15 are available; E-01 and E-02 are items the student may already hold, not overdue.
 */
class ActiveIssueLimitTest {

    private static final Instant NEXT_WEEK = LendingTestDatabase.DESK_TIME.plusSeconds(7 * 24 * 3600);

    private DataSource limitDatabase;

    @BeforeEach
    void e14AndE15AreAvailable() {
        limitDatabase = LendingTestDatabase.freshDatabase();
        for (String itemCode : List.of("E-01", "E-02", "E-14", "E-15")) {
            LendingTestDatabase.addItem(limitDatabase, itemCode);
        }
    }

    private void student101AlreadyHolds(String... itemCodes) {
        for (String itemCode : itemCodes) {
            LendingTestDatabase.addIssue(limitDatabase, itemCode, "student-101", NEXT_WEEK, null);
        }
    }

    private long activeIssuesOfStudent101() {
        return LendingTestDatabase.count(limitDatabase,
                "select count(*) from issue where student_id = 'student-101' and returned_at is null");
    }

    private void printStoredCount(String caseName, Object answer) {
        System.out.println("[" + caseName + "] answer=" + answer + ", stored active issues of student-101="
                + activeIssuesOfStudent101());
    }

    private IssueResult issueE14ToStudent101() {
        return LendingTestDatabase.issueItemUseCase(limitDatabase, BeforeWriteHook.NONE)
                .issue(new IssueCommand("E-14", "staff-1", "student-101"));
    }

    @Test
    void fromZeroActiveIssuesE14IsIssued() {
        IssueResult issueResult = issueE14ToStudent101();

        printStoredCount("0 active", issueResult);
        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(1, activeIssuesOfStudent101());
    }

    @Test
    void fromOneActiveIssueE14IsIssued() {
        student101AlreadyHolds("E-01");

        IssueResult issueResult = issueE14ToStudent101();

        printStoredCount("1 active", issueResult);
        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(2, activeIssuesOfStudent101());
    }

    /** Boundary test: a third issue is refused and the stored count stays 2. */
    @Test
    void thirdIssueIsRefusedAndCountStaysTwo() {
        student101AlreadyHolds("E-01", "E-02");

        IssueResult issueResult = issueE14ToStudent101();

        printStoredCount("2 active", issueResult);
        assertEquals(new IssueResult.Refused(RefusalReason.ACTIVE_ISSUE_LIMIT_REACHED), issueResult);
        assertEquals(2, activeIssuesOfStudent101());
        assertEquals(0, LendingTestDatabase.activeIssues(limitDatabase, "E-14"));
    }

    /** Concurrency test: from count 1, E-14 and E-15 are issued to the same student at the same moment. */
    @Test
    void fromOneActiveIssueTwoConcurrentAttemptsCreateAtMostOneNewIssue() throws Exception {
        student101AlreadyHolds("E-01");
        IssueItemUseCase overlappingUseCase = LendingTestDatabase.issueItemUseCase(limitDatabase,
                LendingTestDatabase.overlapWhenPossible(new CyclicBarrier(2)));

        ExecutorService twoDesks = Executors.newFixedThreadPool(2);
        try {
            Future<IssueResult> e14Attempt = twoDesks.submit(
                    () -> overlappingUseCase.issue(new IssueCommand("E-14", "staff-1", "student-101")));
            Future<IssueResult> e15Attempt = twoDesks.submit(
                    () -> overlappingUseCase.issue(new IssueCommand("E-15", "staff-2", "student-101")));
            List<IssueResult> bothResults = new ArrayList<>(List.of(
                    e14Attempt.get(30, TimeUnit.SECONDS), e15Attempt.get(30, TimeUnit.SECONDS)));

            printStoredCount("2 concurrent from 1", bothResults);
            assertEquals(1, bothResults.stream().filter(attempt -> attempt instanceof IssueResult.Issued).count(),
                    "exactly one new issue, got " + bothResults);
            assertEquals(1, bothResults.stream().filter(attempt -> attempt.equals(
                    new IssueResult.Refused(RefusalReason.ACTIVE_ISSUE_LIMIT_REACHED))).count(), bothResults.toString());
            assertEquals(2, activeIssuesOfStudent101());
        } finally {
            twoDesks.shutdownNow();
        }
    }

    // ---- Retry checks: the idempotency key from session 10 together with the limit ----

    private IdempotentIssue lendingServer() {
        JdbcTransactions jdbcTransactions = new JdbcTransactions(limitDatabase);
        IssueItemUseCase sharedTransactionUseCase = new IssueItemUseCase(new JdbcCatalogQueries(jdbcTransactions),
                new JdbcIssueRepository(jdbcTransactions), new JdbcStaffApprovalRepository(jdbcTransactions),
                jdbcTransactions, LendingTestDatabase.DESK_CLOCK, BeforeWriteHook.NONE);
        return new IdempotentIssue(sharedTransactionUseCase, new JdbcIdempotencyStore(jdbcTransactions), jdbcTransactions);
    }

    @Test
    void retryWithTheSameKeyCreatesNoExtraIssue() {
        student101AlreadyHolds("E-01");
        IdempotentIssue lendingServer = lendingServer();
        IssueCommand e14ForStudent101 = new IssueCommand("E-14", "staff-1", "student-101");

        lendingServer.issue(new IdempotencyKey("intent-e14-101"), 1, e14ForStudent101);
        IdempotentOutcome retryOutcome = lendingServer.issue(new IdempotencyKey("intent-e14-101"), 2, e14ForStudent101);

        printStoredCount("retry same key", retryOutcome);
        assertInstanceOf(IdempotentOutcome.Replayed.class, retryOutcome);
        assertEquals(2, activeIssuesOfStudent101());
    }

    @Test
    void newKeyCannotBypassTheLimit() {
        student101AlreadyHolds("E-01", "E-02");

        IdempotentOutcome newKeyOutcome = lendingServer().issue(
                new IdempotencyKey("intent-new-key"), 1, new IssueCommand("E-15", "staff-1", "student-101"));

        printStoredCount("new key at limit", newKeyOutcome);
        assertEquals(new IdempotentOutcome.Fresh(new IssueResult.Refused(RefusalReason.ACTIVE_ISSUE_LIMIT_REACHED)),
                newKeyOutcome);
        assertEquals(2, activeIssuesOfStudent101());
    }
}
