package lending.issues.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import lending.issues.api.IssueReturnController;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.ReturnItemUseCase;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.shared.jdbc.JdbcTransactions;
import lending.testsupport.LendingTestDatabase;

/** Second operation of the contract: POST /issues/{issueId}/return, against a real PostgreSQL. */
class IssueReturnTest {

    private DataSource e14Database;
    private IssueReturnController returnEndpoint;

    @BeforeEach
    void setUp() {
        e14Database = LendingTestDatabase.freshDatabase();
        LendingTestDatabase.addItem(e14Database, "E-14");
        JdbcTransactions jdbcTransactions = new JdbcTransactions(e14Database);
        returnEndpoint = new IssueReturnController(new ReturnItemUseCase(
                new JdbcIssueRepository(jdbcTransactions), jdbcTransactions, LendingTestDatabase.DESK_CLOCK));
    }

    @Test
    void returnedE14CanBeIssuedToAnotherStudentAndASecondReturnIsHarmless() {
        IssueResult.Issued firstLoan = assertInstanceOf(IssueResult.Issued.class,
                LendingTestDatabase.issueItemUseCase(e14Database, BeforeWriteHook.NONE)
                        .issue(new IssueCommand("E-14", "staff-1", "student-101")));

        ResponseEntity<?> firstReturn = returnEndpoint.returnItem(firstLoan.issueId());
        ResponseEntity<?> repeatedReturn = returnEndpoint.returnItem(firstLoan.issueId());
        IssueResult nextLoan = LendingTestDatabase.issueItemUseCase(e14Database, BeforeWriteHook.NONE)
                .issue(new IssueCommand("E-14", "staff-1", "student-202"));

        assertEquals(HttpStatus.OK, firstReturn.getStatusCode());
        assertEquals(HttpStatus.OK, repeatedReturn.getStatusCode());
        assertEquals(true, ((IssueReturnController.ReturnResponse) repeatedReturn.getBody()).alreadyReturned());
        assertInstanceOf(IssueResult.Issued.class, nextLoan);
        assertEquals(1, LendingTestDatabase.activeIssues(e14Database, "E-14"));
        assertEquals(2, LendingTestDatabase.allIssueRows(e14Database));
    }

    @Test
    void unknownIssueGives404() {
        assertEquals(HttpStatus.NOT_FOUND, returnEndpoint.returnItem(999).getStatusCode());
    }
}
