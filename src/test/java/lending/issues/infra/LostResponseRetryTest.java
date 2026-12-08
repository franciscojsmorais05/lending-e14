package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.api.IssueController;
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
 * Failure test (session 10): the server commits, the response is lost, the client retries.
 * Real PostgreSQL, no Spring container. A timeout does NOT roll anything back: the test checks the
 * database right after the lost response and finds the committed issue.
 */
class LostResponseRetryTest {

    private static final IssueCommand E14_BY_STAFF_1 = new IssueCommand("E-14", "staff-1", "student-101");

    private DataSource e14Database;
    private IdempotentIssue lendingServer;

    @BeforeEach
    void setUp() {
        e14Database = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.execute(e14Database,
                "insert into item (code, model, needs_inspection) values ('E-14', 'Laptop', false)");
        JdbcTransactions jdbcTransactions = new JdbcTransactions(e14Database);
        // The idempotency store and the use case must share ONE JdbcTransactions: same connection, same transaction.
        IssueItemUseCase issueE14UseCase = new IssueItemUseCase(
                new JdbcCatalogQueries(jdbcTransactions), new JdbcIssueRepository(jdbcTransactions),
                new JdbcStaffApprovalRepository(jdbcTransactions), jdbcTransactions,
                LendingTestDatabase.DESK_CLOCK, BeforeWriteHook.NONE);
        lendingServer = new IdempotentIssue(issueE14UseCase, new JdbcIdempotencyStore(jdbcTransactions), jdbcTransactions);
    }

    /** Network between client and server that loses the response AFTER the server has returned (committed). */
    private static final class ResponseLost extends RuntimeException {
    }

    private void sendButLoseResponse(IdempotencyKey intentKey, int attemptNumber, IssueCommand issueCommand) {
        lendingServer.issue(intentKey, attemptNumber, issueCommand); // runs and commits on the server
        throw new ResponseLost();            // the client never sees the result
    }

    @Test
    void retryAfterLostResponseReplaysTheFirstResultAndCreatesNoSecondIssue() {
        IdempotencyKey intentKey = new IdempotencyKey("intent-7f3a");

        assertThrows(ResponseLost.class, () -> sendButLoseResponse(intentKey, 1, E14_BY_STAFF_1));
        // The client timed out, but the server had committed.
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
        long firstIssueId = LendingTestDatabase.count(e14Database, "select id from issue where item_code = 'E-14'");

        IdempotentOutcome retryAnswer = lendingServer.issue(intentKey, 2, E14_BY_STAFF_1);

        IdempotentOutcome.Replayed replayedOutcome = assertInstanceOf(IdempotentOutcome.Replayed.class, retryAnswer);
        assertEquals(new IssueResult.Issued(firstIssueId, "E-14"), replayedOutcome.result());
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
        assertEquals(1, LendingTestDatabase.allIssueRows(e14Database));
    }

    @Test
    void sameKeyWithChangedDataIsRejectedAndChangesNothing() {
        IdempotencyKey intentKey = new IdempotencyKey("intent-7f3a");
        lendingServer.issue(intentKey, 1, E14_BY_STAFF_1);

        IdempotentOutcome idempotentOutcome = lendingServer.issue(intentKey, 2, new IssueCommand("E-14", "staff-2", "student-101"));

        assertInstanceOf(IdempotentOutcome.KeyReusedWithDifferentData.class, idempotentOutcome);
        assertEquals(1, LendingTestDatabase.allIssueRows(e14Database));
        assertEquals(1, LendingTestDatabase.count(e14Database, "select count(*) from idempotency_record"));
    }

    @Test
    void newKeyCannotBypassTheAvailabilityRule() {
        lendingServer.issue(new IdempotencyKey("intent-1"), 1, E14_BY_STAFF_1);

        IdempotentOutcome idempotentOutcome = lendingServer.issue(new IdempotencyKey("intent-2"), 1, E14_BY_STAFF_1);

        assertEquals(new IdempotentOutcome.Fresh(new IssueResult.Refused(RefusalReason.ALREADY_ISSUED)), idempotentOutcome);
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
    }

    /** Variant: two retries of the same intent arrive at the same time. */
    @Test
    void twoParallelRetriesUnderOneKeyCreateOneIssue() throws Exception {
        IdempotencyKey intentKey = new IdempotencyKey("intent-parallel");
        CyclicBarrier startTogether = new CyclicBarrier(2);
        ExecutorService clientThreads = Executors.newFixedThreadPool(2);
        try {
            Future<IdempotentOutcome> retryAttempt2 = clientThreads.submit(() -> {
                startTogether.await(10, TimeUnit.SECONDS);
                return lendingServer.issue(intentKey, 2, E14_BY_STAFF_1);
            });
            Future<IdempotentOutcome> retryAttempt3 = clientThreads.submit(() -> {
                startTogether.await(10, TimeUnit.SECONDS);
                return lendingServer.issue(intentKey, 3, E14_BY_STAFF_1);
            });
            List<IdempotentOutcome> bothRetryOutcomes = List.of(retryAttempt2.get(20, TimeUnit.SECONDS), retryAttempt3.get(20, TimeUnit.SECONDS));

            assertEquals(1, bothRetryOutcomes.stream().filter(retryOutcome -> retryOutcome instanceof IdempotentOutcome.Fresh).count(), bothRetryOutcomes.toString());
            assertEquals(1, bothRetryOutcomes.stream().filter(retryOutcome -> retryOutcome instanceof IdempotentOutcome.Replayed).count(), bothRetryOutcomes.toString());
            assertEquals(1, LendingTestDatabase.allIssueRows(e14Database));
        } finally {
            clientThreads.shutdownNow();
        }
    }

    /** The four cases of the contract, as HTTP answers (controller called directly, no Spring container). */
    @Test
    void httpAnswersForTheFourCases() {
        IssueController issuesEndpoint = new IssueController(lendingServer);
        IssueController.IssueRequest e14Request = new IssueController.IssueRequest("E-14", "staff-1", "student-101");

        ResponseEntity<?> firstPost = issuesEndpoint.issue("intent-a", 1, e14Request);
        ResponseEntity<?> retryAnswer = issuesEndpoint.issue("intent-a", 2, e14Request);
        ResponseEntity<?> changedDataPost = issuesEndpoint.issue("intent-a", 3, new IssueController.IssueRequest("E-14", "staff-2", "student-101"));
        ResponseEntity<?> newKeyPost = issuesEndpoint.issue("intent-b", 1, e14Request);

        assertEquals(HttpStatus.CREATED, firstPost.getStatusCode());
        assertEquals("false", firstPost.getHeaders().getFirst("Idempotent-Replayed"));
        assertEquals(HttpStatus.CREATED, retryAnswer.getStatusCode());
        assertEquals("true", retryAnswer.getHeaders().getFirst("Idempotent-Replayed"));
        assertEquals(firstPost.getBody(), retryAnswer.getBody());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, changedDataPost.getStatusCode());
        assertEquals(HttpStatus.CONFLICT, newKeyPost.getStatusCode());
        assertEquals(1, LendingTestDatabase.allIssueRows(e14Database));
    }
}
