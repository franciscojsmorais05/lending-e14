package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.api.IssueController;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IdempotentIssue;
import lending.issues.application.IssueItemUseCase;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/**
 * Session 12: the three demo paths through the HTTP adapter against a real PostgreSQL.
 * Each path prints the answer and the stored issue table, which is the evidence asked for.
 */
class DemoPathsTest {

    private DataSource demoDatabase;
    private IssueController issuesEndpoint;

    @BeforeEach
    void e14IsAvailable() {
        demoDatabase = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.addItem(demoDatabase, "E-14");
        JdbcTransactions jdbcTransactions = new JdbcTransactions(demoDatabase);
        IssueItemUseCase issueItemUseCase = new IssueItemUseCase(new JdbcCatalogQueries(jdbcTransactions),
                new JdbcIssueRepository(jdbcTransactions), new JdbcStaffApprovalRepository(jdbcTransactions),
                jdbcTransactions, LendingTestDatabase.DESK_CLOCK, BeforeWriteHook.NONE);
        issuesEndpoint = new IssueController(
                new IdempotentIssue(issueItemUseCase, new JdbcIdempotencyStore(jdbcTransactions), jdbcTransactions));
    }

    private void printDemo(String pathName, ResponseEntity<?> httpAnswer) {
        System.out.println("DEMO " + pathName + ": HTTP " + httpAnswer.getStatusCode()
                + ", Idempotent-Replayed=" + httpAnswer.getHeaders().getFirst("Idempotent-Replayed")
                + ", body=" + httpAnswer.getBody());
        System.out.println("DEMO " + pathName + ": " + LendingTestDatabase.issueTableState(demoDatabase));
    }

    @Test
    void successPathIssuesE14() {
        ResponseEntity<?> issueAnswer = issuesEndpoint.issue("demo-success", 1,
                new IssueController.IssueRequest("E-14", "staff-1", "student-101"));

        printDemo("success", issueAnswer);
        assertEquals(HttpStatus.CREATED, issueAnswer.getStatusCode());
        assertEquals(1, LendingTestDatabase.activeIssues(demoDatabase, "E-14"));
    }

    @Test
    void refusalPathKeepsTheStoredStateUnchanged() {
        issuesEndpoint.issue("demo-first-loan", 1, new IssueController.IssueRequest("E-14", "staff-1", "student-101"));

        ResponseEntity<?> refusalAnswer = issuesEndpoint.issue("demo-refusal", 1,
                new IssueController.IssueRequest("E-14", "staff-2", "student-202"));

        printDemo("refusal", refusalAnswer);
        assertEquals(HttpStatus.CONFLICT, refusalAnswer.getStatusCode());
        assertEquals(1, LendingTestDatabase.allIssueRows(demoDatabase));
    }

    @Test
    void safeRetryAfterLostResponseReplaysTheFirstAnswer() {
        IssueController.IssueRequest e14Request = new IssueController.IssueRequest("E-14", "staff-1", "student-101");
        assertThrows(IllegalStateException.class, () -> {
            issuesEndpoint.issue("demo-retry", 1, e14Request); // the server commits
            throw new IllegalStateException("response lost on the way back");
        });

        ResponseEntity<?> retryAnswer = issuesEndpoint.issue("demo-retry", 2, e14Request);

        printDemo("safe retry", retryAnswer);
        assertEquals(HttpStatus.CREATED, retryAnswer.getStatusCode());
        assertEquals("true", retryAnswer.getHeaders().getFirst("Idempotent-Replayed"));
        assertEquals(1, LendingTestDatabase.allIssueRows(demoDatabase));
    }
}
