package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IdempotencyKey;
import lending.issues.application.IdempotentIssue;
import lending.issues.application.IssueItemUseCase;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/**
 * Session 11 against a real PostgreSQL. student-101 holds E-09, which was due yesterday, so the student
 * has an overdue item. E-14 and E-15 are available. Staff may approve an issue of E-14 in writing.
 */
class OverdueApprovalTest {

    private static final Instant DESK_TIME = LendingTestDatabase.DESK_TIME;
    private static final Instant TOMORROW = DESK_TIME.plusSeconds(24 * 3600);
    private static final IssueCommand E14_FOR_STUDENT_101 = new IssueCommand("E-14", "staff-1", "student-101");

    private DataSource e14Database;
    private IssueItemUseCase issueItemUseCase;

    @BeforeEach
    void student101HasAnOverdueItem() {
        e14Database = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.addItem(e14Database, "E-09");
        LendingTestDatabase.addItem(e14Database, "E-14");
        LendingTestDatabase.addItem(e14Database, "E-15");
        LendingTestDatabase.addIssue(e14Database, "E-09", "student-101", DESK_TIME.minusSeconds(24 * 3600), null);
        issueItemUseCase = LendingTestDatabase.issueItemUseCase(e14Database, BeforeWriteHook.NONE);
    }

    private long e14IssueRows() {
        return LendingTestDatabase.count(e14Database, "select count(*) from issue where item_code = 'E-14'");
    }

    private void printDatabaseState(String caseName) {
        System.out.println("[" + caseName + "] E-14 issue rows=" + e14IssueRows()
                + ", active E-14 issues=" + LendingTestDatabase.activeIssues(e14Database, "E-14")
                + ", E-14 issues with approval=" + LendingTestDatabase.count(e14Database,
                        "select count(*) from issue where item_code = 'E-14' and approval_id is not null"));
    }

    /** Case 1, new behaviour: fails before the change, passes after it. */
    @Test
    void validApprovalIssuesE14AndRecordsWhichApprovalWasUsed() {
        long approvalId = LendingTestDatabase.addApproval(e14Database, "student-101", "E-14", TOMORROW, null);

        IssueResult issueResult = issueItemUseCase.issue(E14_FOR_STUDENT_101);

        printDatabaseState("valid approval");
        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
        assertEquals(1, LendingTestDatabase.count(e14Database,
                "select count(*) from issue where item_code = 'E-14' and student_id = 'student-101' and approval_id = ?",
                approvalId));
    }

    /** Case 2, old refusal kept as a regression test. */
    @Test
    void overdueStudentWithoutApprovalIsStillRefused() {
        IssueResult issueResult = issueItemUseCase.issue(E14_FOR_STUDENT_101);

        printDatabaseState("no approval");
        assertEquals(new IssueResult.Refused(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), issueResult);
        assertEquals(0, e14IssueRows());
    }

    /** Case 3, invalid approval: it names E-15, not E-14. */
    @Test
    void approvalForE15CannotAuthorizeE14() {
        LendingTestDatabase.addApproval(e14Database, "student-101", "E-15", TOMORROW, null);

        IssueResult issueResult = issueItemUseCase.issue(E14_FOR_STUDENT_101);

        assertEquals(new IssueResult.Refused(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), issueResult);
        assertEquals(0, e14IssueRows());
    }

    /** Case 4, invalid approval: revoked before the issue (H2). */
    @Test
    void revokedApprovalIsRefusedAndWritesNothing() {
        LendingTestDatabase.addApproval(e14Database, "student-101", "E-14", TOMORROW, DESK_TIME.minusSeconds(600));

        IssueResult issueResult = issueItemUseCase.issue(E14_FOR_STUDENT_101);

        assertEquals(new IssueResult.Refused(RefusalReason.STUDENT_HAS_OVERDUE_ITEM), issueResult);
        assertEquals(0, e14IssueRows());
    }

    /** Case 5, invalid approval: expired (H1). */
    @Test
    void expiredApprovalIsRefused() {
        LendingTestDatabase.addApproval(e14Database, "student-101", "E-14", DESK_TIME.minusSeconds(1), null);

        assertEquals(new IssueResult.Refused(RefusalReason.STUDENT_HAS_OVERDUE_ITEM),
                issueItemUseCase.issue(E14_FOR_STUDENT_101));
    }

    /** Case 6, invalid approval: it was given to another student. */
    @Test
    void approvalForAnotherStudentDoesNotCount() {
        LendingTestDatabase.addApproval(e14Database, "student-202", "E-14", TOMORROW, null);

        assertEquals(new IssueResult.Refused(RefusalReason.STUDENT_HAS_OVERDUE_ITEM),
                issueItemUseCase.issue(E14_FOR_STUDENT_101));
    }

    /** Case 7, concurrent issue: two desks use the same approval for E-14 at the same moment. */
    @Test
    void twoConcurrentApprovedIssuesOfE14CreateAtMostOneIssue() throws Exception {
        LendingTestDatabase.addApproval(e14Database, "student-101", "E-14", TOMORROW, null);
        CyclicBarrier bothDesksPassedTheRule = new CyclicBarrier(2);
        IssueItemUseCase overlappingUseCase = LendingTestDatabase.issueItemUseCase(e14Database, () -> {
            try {
                bothDesksPassedTheRule.await(10, TimeUnit.SECONDS);
            } catch (Exception barrierFailure) {
                throw new IllegalStateException("The two attempts did not overlap", barrierFailure);
            }
        });

        ExecutorService twoDesks = Executors.newFixedThreadPool(2);
        try {
            Future<IssueResult> deskOne = twoDesks.submit(() -> overlappingUseCase.issue(E14_FOR_STUDENT_101));
            Future<IssueResult> deskTwo = twoDesks.submit(
                    () -> overlappingUseCase.issue(new IssueCommand("E-14", "staff-2", "student-101")));
            List<IssueResult> bothResults = new ArrayList<>(List.of(
                    deskOne.get(20, TimeUnit.SECONDS), deskTwo.get(20, TimeUnit.SECONDS)));

            printDatabaseState("concurrent approved issues");
            assertEquals(1, bothResults.stream().filter(desk -> desk instanceof IssueResult.Issued).count(),
                    bothResults.toString());
            assertTrue(bothResults.contains(new IssueResult.Refused(RefusalReason.ALREADY_ISSUED)), bothResults.toString());
            assertEquals(1, e14IssueRows());
        } finally {
            twoDesks.shutdownNow();
        }
    }

    /** The operation log names the operation and the outcome, never the student or the staff member. */
    @Test
    void operationLogEntryHasNoPersonalData() {
        LendingTestDatabase.addApproval(e14Database, "student-101", "E-14", TOMORROW, null);
        JdbcTransactions jdbcTransactions = new JdbcTransactions(e14Database);
        IssueItemUseCase sharedTransactionUseCase = new IssueItemUseCase(new JdbcCatalogQueries(jdbcTransactions),
                new JdbcIssueRepository(jdbcTransactions), new JdbcStaffApprovalRepository(jdbcTransactions),
                jdbcTransactions, LendingTestDatabase.DESK_CLOCK, BeforeWriteHook.NONE);
        IdempotentIssue lendingServer = new IdempotentIssue(sharedTransactionUseCase,
                new JdbcIdempotencyStore(jdbcTransactions), jdbcTransactions);

        List<String> capturedLogLines = new ArrayList<>();
        Logger operationLogger = Logger.getLogger(IdempotentIssue.class.getName());
        Handler logCapture = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                capturedLogLines.add(new SimpleFormatter().formatMessage(logRecord));
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        operationLogger.addHandler(logCapture);
        try {
            lendingServer.issue(new IdempotencyKey("intent-approved-e14"), 1, E14_FOR_STUDENT_101);
        } finally {
            operationLogger.removeHandler(logCapture);
        }

        String operationLogLine = capturedLogLines.stream()
                .filter(logLine -> logLine.contains("operation=intent-approved-e14")).findFirst().orElseThrow();
        System.out.println("[checked log entry] " + operationLogLine);
        assertTrue(operationLogLine.contains("attempt=1 item=E-14"), operationLogLine);
        assertFalse(operationLogLine.contains("student-101"), operationLogLine);
        assertFalse(operationLogLine.contains("staff-1"), operationLogLine);
    }
}
