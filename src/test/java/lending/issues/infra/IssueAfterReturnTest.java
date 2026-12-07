package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IssueItemUseCase;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/**
 * Own edge cases (session 8, deliverable 4).
 *
 * Returned then issued again: E-14 was lent before and returned (Session 6 walkthrough: Jose returns E-14).
 * Detects the defect of protecting the invariant with a plain unique constraint on item_code: that
 * would also pass the race test, but it would refuse E-14 forever after its first loan.
 */
class IssueAfterReturnTest {

    private DataSource e14Database;
    private IssueItemUseCase issueE14UseCase;

    @BeforeEach
    void setUp() {
        e14Database = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.execute(e14Database,
                "insert into item (code, model, needs_inspection) values ('E-14', 'Laptop', false)");
        JdbcTransactions jdbcTransactions = new JdbcTransactions(e14Database);
        issueE14UseCase = new IssueItemUseCase(
                new JdbcCatalogQueries(jdbcTransactions), new JdbcIssueRepository(jdbcTransactions), jdbcTransactions, BeforeWriteHook.NONE);
    }

    @Test
    void e14CanBeIssuedAgainAfterItWasReturned() {
        LendingTestDatabase.execute(e14Database,
                "insert into issue (item_code, staff_id, returned_at) values ('E-14', 'staff-1', now())");

        IssueResult issueResult = issueE14UseCase.issue(new IssueCommand("E-14", "staff-2"));

        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
        assertEquals(2, LendingTestDatabase.allIssueRows(e14Database), "the returned issue stays as history");
    }

    @Test
    void refusalBecauseOfInspectionWritesNothing() {
        LendingTestDatabase.execute(e14Database, "update item set needs_inspection = true where code = 'E-14'");

        IssueResult issueResult = issueE14UseCase.issue(new IssueCommand("E-14", "staff-1"));

        assertEquals(new IssueResult.Refused(RefusalReason.NEEDS_INSPECTION), issueResult);
        assertEquals(0, LendingTestDatabase.allIssueRows(e14Database));
    }
}
